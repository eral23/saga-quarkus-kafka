package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderSagaOrchestrator;
import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.model.OrderSaga;
import com.acme.ecommerce.order.domain.model.OrderStatus;
import com.acme.ecommerce.order.domain.model.RefundStatus;
import com.acme.ecommerce.order.domain.model.SagaStep;
import com.acme.ecommerce.order.infrastructure.messaging.CommandTypes;
import com.acme.ecommerce.order.infrastructure.messaging.inbox.ProcessedEventRepository;
import com.acme.ecommerce.order.infrastructure.messaging.outbox.OutboxEventRepository;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderEntityRepository;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderSagaEntity;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderSagaEntityRepository;
import com.acme.ecommerce.order.infrastructure.persistence.panache.RefundEntity;
import com.acme.ecommerce.order.infrastructure.persistence.panache.RefundEntityRepository;
import com.acme.ecommerce.order.infrastructure.scheduler.SagaWatchman;
import com.acme.ecommerce.payment.commands.RefundPayment;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Prueba el reembolso de un cobro recibido después de iniciar la compensación. */
@QuarkusTest
class RefundFlowTest {

    private static final BigDecimal AMOUNT = new BigDecimal("99.8000");

    @Inject
    SagaWatchman watchman;

    @Inject
    OrderService orderService;

    @Inject
    TestSagaCommandsReader commands;

    @Inject
    TestInventoryEventsProducer inventory;

    @Inject
    TestPaymentEventsProducer pagos;

    @Inject
    TestDlqReader dlq;

    @Inject
    OrderEntityRepository orders;

    @Inject
    OrderSagaEntityRepository sagas;

    @Inject
    RefundEntityRepository refunds;

    @Inject
    ProcessedEventRepository inbox;

    @Inject
    OutboxEventRepository outbox;

    @Inject
    OrderSagaOrchestrator orchestrator;

    @Test
    void rosasStory_aLatePayment_isRefunded_andEveryPaperEndsRight() {
        UUID orderId = anOrderWhereTheWatchmanGaveUpOnPagos();

        // Cobro tardío.
        UUID paymentId = UUID.randomUUID();
        PaymentCompleted late = aPaymentCompleted(orderId, paymentId);
        pagos.send(orderId.toString(), late);

        waitUntil(() -> commands.refundPaymentFor(orderId).size() == 1);
        RefundPayment refund = commands.refundPaymentFor(orderId).get(0);
        assertEquals(paymentId, refund.getPaymentId(), "give back THAT payment");
        assertEquals("late PaymentCompleted after timeout: payment", refund.getReason());
        assertEquals(RefundStatus.PENDING, refundOf(orderId).getStatus(), "noted in the refunds book");
        assertEquals(SagaStep.RELEASING_STOCK, sagaOf(orderId).getStep(), "the saga page did not move");
        assertTrue(dlq.findCompleted(late.getEventId()).isEmpty(), "a late payment is not an alarm any more");

        // Liberación confirmada: se rechaza el pedido.
        inventory.send(orderId.toString(), aStockReleased(orderId));
        waitUntil(() -> statusOf(orderId) == OrderStatus.REJECTED);

        // Reembolso confirmado.
        pagos.send(orderId.toString(), aPaymentRefunded(orderId, paymentId));
        waitUntil(() -> refundOf(orderId).getStatus() == RefundStatus.DONE);

        assertEquals(OrderStatus.REJECTED, statusOf(orderId), "the order slip: REJECTED (never 'REFUNDED')");
        assertEquals(SagaStep.REJECTED, sagaOf(orderId).getStep(), "the saga page: REJECTED");
        assertEquals(RefundStatus.DONE, refundOf(orderId).getStatus(), "the refunds book: DONE");
    }

    @Test
    void theSameLatePayment_twice_asksForOnlyOneRefund() {
        UUID orderId = anOrderWhereTheWatchmanGaveUpOnPagos();
        UUID paymentId = UUID.randomUUID();

        // Cobro repetido con un eventId distinto.
        PaymentCompleted first = aPaymentCompleted(orderId, paymentId);
        PaymentCompleted repeated = aPaymentCompleted(orderId, paymentId);
        pagos.send(orderId.toString(), first);
        pagos.send(orderId.toString(), repeated);
        waitUntil(() -> processed(first.getEventId()) && processed(repeated.getEventId()));

        assertEquals(1, outboxNotes(orderId, CommandTypes.REFUND_PAYMENT), "one order, one refund");
        waitUntil(() -> commands.refundPaymentFor(orderId).size() == 1);
    }

    @Test
    void pagosDoesNotConfirmTheRefund_theWatchmanInsists_untilItDoes() {
        UUID orderId = anOrderWhereTheWatchmanGaveUpOnPagos();
        UUID paymentId = UUID.randomUUID();
        pagos.send(orderId.toString(), aPaymentCompleted(orderId, paymentId));
        waitUntil(() -> commands.refundPaymentFor(orderId).size() == 1);
        // Sin respuesta de payment-service.

        watchman.patrol(sixteenMinutesLater());

        waitUntil(() -> commands.refundPaymentFor(orderId).size() == 2);
        List<RefundPayment> sent = commands.refundPaymentFor(orderId);
        assertEquals(sent.get(0).getPaymentId(), sent.get(1).getPaymentId(), "the SAME payment again");
        assertNotEquals(sent.get(0).getCommandId(), sent.get(1).getCommandId(), "but a NEW order (commandId)");
        RefundEntity refund = refundOf(orderId);
        assertEquals(RefundStatus.PENDING, refund.getStatus(), "a compensation is never abandoned");
        assertEquals(1, refund.getTimeouts(), "the watchman noted its visit");

        pagos.send(orderId.toString(), aPaymentRefunded(orderId, paymentId));
        waitUntil(() -> refundOf(orderId).getStatus() == RefundStatus.DONE);
    }

    @Test
    void aRepeatedPaymentRefunded_changesNothing() {
        UUID orderId = anOrderWhereTheWatchmanGaveUpOnPagos();
        UUID paymentId = UUID.randomUUID();
        pagos.send(orderId.toString(), aPaymentCompleted(orderId, paymentId));
        waitUntil(() -> commands.refundPaymentFor(orderId).size() == 1);
        pagos.send(orderId.toString(), aPaymentRefunded(orderId, paymentId));
        waitUntil(() -> refundOf(orderId).getStatus() == RefundStatus.DONE);
        long versionWhenDone = refundOf(orderId).getVersion();

        // Confirmación repetida con un eventId distinto.
        PaymentRefunded again = aPaymentRefunded(orderId, paymentId);
        pagos.send(orderId.toString(), again);
        waitUntil(() -> processed(again.getEventId()));

        assertEquals(versionWhenDone, refundOf(orderId).getVersion(), "not even saved");
        assertTrue(dlq.findRefunded(again.getEventId()).isEmpty(), "repeated is not an alarm");
    }

    @Test
    void aRefundThatWasNeverRequested_goesToTheDlq() {
        UUID orderId = aNewOrder();   // sin reembolso registrado

        PaymentRefunded unasked = aPaymentRefunded(orderId, UUID.randomUUID());
        pagos.send(orderId.toString(), unasked);

        waitUntil(() -> dlq.findRefunded(unasked.getEventId()).isPresent());
        ConsumerRecord<String, PaymentRefunded> deadLetter = dlq.findRefunded(unasked.getEventId()).orElseThrow();
        String reason = TestDlqReader.header(deadLetter, "dead-letter-reason");
        assertTrue(reason != null && reason.contains("was never requested"), "reason: " + reason);
        assertFalse(processed(unasked.getEventId()), "rolled back: not marked in the Inbox");
    }

    @Test
    void aRefundPageThatMovedOrClosed_afterTheWatchmanMadeHisList_isLeftAlone() {
        UUID orderId = anOrderWhereTheWatchmanGaveUpOnPagos();
        UUID paymentId = UUID.randomUUID();
        pagos.send(orderId.toString(), aPaymentCompleted(orderId, paymentId));
        waitUntil(() -> outboxNotes(orderId, CommandTypes.REFUND_PAYMENT) == 1);
        RefundEntity before = refundOf(orderId);

        // 1) Corte anterior a la última modificación: no debe reprocesarse.
        orchestrator.onRefundTimeout(orderId, before.getUpdatedAt().minusSeconds(1));
        RefundEntity after = refundOf(orderId);
        assertEquals(0, after.getTimeouts(), "no visit noted");
        assertEquals(before.getVersion(), after.getVersion(), "not even saved");
        assertEquals(1, outboxNotes(orderId, CommandTypes.REFUND_PAYMENT), "no second 'devuelve' yet");

        // 2) Reembolso ya confirmado: no debe reprocesarse.
        pagos.send(orderId.toString(), aPaymentRefunded(orderId, paymentId));
        waitUntil(() -> refundOf(orderId).getStatus() == RefundStatus.DONE);
        orchestrator.onRefundTimeout(orderId, Instant.now().plus(Duration.ofHours(1)));
        assertEquals(1, outboxNotes(orderId, CommandTypes.REFUND_PAYMENT), "a DONE refund is never asked again");
    }

    // ---------------- Métodos auxiliares ----------------

    /** Pedido en compensación tras agotar los reintentos de cobro. */
    private UUID anOrderWhereTheWatchmanGaveUpOnPagos() {
        UUID orderId = aNewOrder();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        inventory.send(orderId.toString(), aStockReserved(orderId));
        waitUntil(() -> commands.chargePaymentFor(orderId).size() == 1);
        for (int visit = 1; visit <= OrderSaga.MAX_PAYMENT_RETRIES + 1; visit++) {
            watchman.patrol(sixteenMinutesLater());
        }
        waitUntil(() -> commands.releaseStockFor(orderId).size() == 1);
        assertEquals(SagaStep.RELEASING_STOCK, sagaOf(orderId).getStep());
        assertEquals("timeout: payment", sagaOf(orderId).getRejectionReason());
        return orderId;
    }

    private long outboxNotes(UUID orderId, String type) {
        return QuarkusTransaction.requiringNew().call(() ->
                outbox.count("aggregateId = ?1 and eventType = ?2", orderId, type));
    }

    /** Instante posterior al timeout de 15 minutos. */
    private static Instant sixteenMinutesLater() {
        return Instant.now().plus(Duration.ofMinutes(16));
    }

    private UUID aNewOrder() {
        return orderService.createOrder(new CreateOrderCommand(UUID.randomUUID(), "PEN",
                List.of(new CreateOrderCommand.Line("SKU-1001", 2, new BigDecimal("49.90"))))).getId();
    }

    private OrderStatus statusOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> orders.findById(orderId).getStatus());
    }

    private OrderSagaEntity sagaOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> sagas.findById(orderId));
    }

    private RefundEntity refundOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> refunds.findById(orderId));
    }

    private boolean processed(UUID eventId) {
        return QuarkusTransaction.requiringNew().call(() -> inbox.alreadyProcessed(eventId));
    }

    private static void waitUntil(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!condition.getAsBoolean()) {
            assertTrue(Instant.now().isBefore(deadline), "timed out waiting for the saga");
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static StockReserved aStockReserved(UUID orderId) {
        return StockReserved.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now()).setOrderId(orderId).build();
    }

    private static StockReleased aStockReleased(UUID orderId) {
        return StockReleased.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now()).setOrderId(orderId).build();
    }

    private static PaymentCompleted aPaymentCompleted(UUID orderId, UUID paymentId) {
        return PaymentCompleted.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now())
                .setPaymentId(paymentId).setOrderId(orderId).setAmount(AMOUNT).setCurrency("PEN").build();
    }

    private static PaymentRefunded aPaymentRefunded(UUID orderId, UUID paymentId) {
        return PaymentRefunded.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now())
                .setPaymentId(paymentId).setOrderId(orderId).setCustomerId(UUID.randomUUID())
                .setAmount(AMOUNT).setCurrency("PEN").build();
    }
}
