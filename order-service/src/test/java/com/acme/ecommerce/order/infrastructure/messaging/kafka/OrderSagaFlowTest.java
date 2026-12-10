package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockRejectionReason;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderStatus;
import com.acme.ecommerce.order.domain.model.SagaStep;
import com.acme.ecommerce.order.infrastructure.messaging.CommandTypes;
import com.acme.ecommerce.order.infrastructure.messaging.inbox.ProcessedEventRepository;
import com.acme.ecommerce.order.infrastructure.messaging.outbox.OutboxEventRepository;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderEntityRepository;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderSagaEntity;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderSagaEntityRepository;
import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentFailureReason;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Prueba el flujo completo de la saga con Kafka, simulando las respuestas de inventory-service y payment-service. */
@QuarkusTest
class OrderSagaFlowTest {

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
    OutboxEventRepository outbox;

    @Inject
    ProcessedEventRepository inbox;

    @Test
    void happyPath_reserve_thenCharge_thenApprove() {
        Order order = aNewOrder();
        UUID orderId = order.getId();

        // 1) Se solicita la reserva de stock.
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        ReserveStock reserve = commands.reserveStockFor(orderId).get(0);
        assertEquals("SKU-1001", reserve.getLines().get(0).getProductId());
        assertEquals(2, reserve.getLines().get(0).getQuantity());
        assertEquals(SagaStep.RESERVING_STOCK, sagaOf(orderId).getStep());

        // 2) Stock reservado: se solicita el cobro.
        inventory.send(orderId.toString(), aStockReserved(orderId));
        waitUntil(() -> commands.chargePaymentFor(orderId).size() == 1);
        ChargePayment charge = commands.chargePaymentFor(orderId).get(0);
        assertEquals(order.getCustomerId(), charge.getCustomerId());
        assertEquals(0, order.getTotalAmount().compareTo(charge.getAmount()), "compareTo, never equals");
        assertEquals("PEN", charge.getCurrency());

        // 3) Cobro completado: se aprueba el pedido.
        pagos.send(orderId.toString(), aPaymentCompleted(orderId));
        waitUntil(() -> statusOf(orderId) == OrderStatus.APPROVED);
        assertEquals(SagaStep.APPROVED, sagaOf(orderId).getStep());
        assertTrue(commands.releaseStockFor(orderId).isEmpty(), "nothing to compensate");
    }

    @Test
    void noStock_rejectsTheOrder_withoutEverCharging() {
        UUID orderId = aNewOrder().getId();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);

        inventory.send(orderId.toString(), aStockRejected(orderId));

        waitUntil(() -> statusOf(orderId) == OrderStatus.REJECTED);
        OrderSagaEntity saga = sagaOf(orderId);
        assertEquals(SagaStep.REJECTED, saga.getStep());
        assertEquals("stock: OUT_OF_STOCK", saga.getRejectionReason());
        assertEquals(0, outboxNotes(orderId, CommandTypes.CHARGE_PAYMENT), "nothing was charged: nothing to undo");
    }

    @Test
    void paymentFailed_releasesTheStock_thenRejects() {
        UUID orderId = aNewOrder().getId();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        inventory.send(orderId.toString(), aStockReserved(orderId));
        waitUntil(() -> commands.chargePaymentFor(orderId).size() == 1);

        // Cobro rechazado: se inicia la compensación.
        pagos.send(orderId.toString(), aPaymentFailed(orderId));
        waitUntil(() -> commands.releaseStockFor(orderId).size() == 1);
        assertEquals(SagaStep.RELEASING_STOCK, sagaOf(orderId).getStep());
        assertEquals(OrderStatus.PENDING, statusOf(orderId), "not rejected yet: the seat is still being returned");

        // El pedido se rechaza cuando se confirma la liberación.
        inventory.send(orderId.toString(), aStockReleased(orderId));
        waitUntil(() -> statusOf(orderId) == OrderStatus.REJECTED);
        assertEquals("payment: AMOUNT_LIMIT_EXCEEDED", sagaOf(orderId).getRejectionReason());
    }

    @Test
    void aRepeatedStockReserved_chargesOnlyOnce() {
        UUID orderId = aNewOrder().getId();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);

        // Evento repetido con un eventId distinto: el Inbox no lo descarta.
        StockReserved first = aStockReserved(orderId);
        StockReserved repeated = aStockReserved(orderId);
        inventory.send(orderId.toString(), first);
        inventory.send(orderId.toString(), repeated);
        waitUntil(() -> processed(first.getEventId()) && processed(repeated.getEventId()));

        assertEquals(1, outboxNotes(orderId, CommandTypes.CHARGE_PAYMENT), "💺 the notebook: ONE charge, not two");
        assertEquals(SagaStep.CHARGING_PAYMENT, sagaOf(orderId).getStep());
    }

    @Test
    void aPaymentThatWasNeverAskedFor_goesToTheDlq() {
        UUID orderId = aNewOrder().getId();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);

        // Cobro recibido durante la reserva.
        PaymentCompleted unasked = aPaymentCompleted(orderId);
        pagos.send(orderId.toString(), unasked);

        waitUntil(() -> dlq.findCompleted(unasked.getEventId()).isPresent());
        ConsumerRecord<String, PaymentCompleted> deadLetter = dlq.findCompleted(unasked.getEventId()).orElseThrow();
        String reason = TestDlqReader.header(deadLetter, "dead-letter-reason");
        assertTrue(reason != null && reason.contains("cannot accept PaymentCompleted in step RESERVING_STOCK"),
                "unexpected reason: " + reason);
        assertEquals(OrderStatus.PENDING, statusOf(orderId), "nothing changed");
        assertEquals(SagaStep.RESERVING_STOCK, sagaOf(orderId).getStep());
    }

    @Test
    void anAnswerForAnOrderWithoutSaga_goesToTheDlq() {
        UUID ghostOrderId = UUID.randomUUID();

        inventory.send(ghostOrderId.toString(), aStockReserved(ghostOrderId));

        waitUntil(() -> dlq.findInventory(ghostOrderId.toString()).isPresent());
        ConsumerRecord<String, ?> deadLetter = dlq.findInventory(ghostOrderId.toString()).orElseThrow();
        assertTrue(deadLetter.value() instanceof StockReserved, "the DLQ keeps the original event, in Avro");
        String reason = TestDlqReader.header(deadLetter, "dead-letter-reason");
        assertTrue(reason != null && reason.contains("was not found"), "unexpected reason: " + reason);
    }

    // ---------------- Métodos auxiliares ----------------

    private Order aNewOrder() {
        return orderService.createOrder(new CreateOrderCommand(UUID.randomUUID(), "PEN",
                List.of(new CreateOrderCommand.Line("SKU-1001", 2, new BigDecimal("49.90")))));
    }

    private OrderStatus statusOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> orders.findById(orderId).getStatus());
    }

    private OrderSagaEntity sagaOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> sagas.findById(orderId));
    }

    private long outboxNotes(UUID orderId, String type) {
        return QuarkusTransaction.requiringNew().call(() ->
                outbox.count("aggregateId = ?1 and eventType = ?2", orderId, type));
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

    private static StockRejected aStockRejected(UUID orderId) {
        return StockRejected.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now()).setOrderId(orderId)
                .setReason(StockRejectionReason.OUT_OF_STOCK).setDetail("SKU-1001: requested 2, available 0").build();
    }

    private static StockReleased aStockReleased(UUID orderId) {
        return StockReleased.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now()).setOrderId(orderId).build();
    }

    private static PaymentCompleted aPaymentCompleted(UUID orderId) {
        return PaymentCompleted.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now())
                .setPaymentId(UUID.randomUUID()).setOrderId(orderId)
                .setAmount(new BigDecimal("99.8000")).setCurrency("PEN").build();
    }

    private static PaymentFailed aPaymentFailed(UUID orderId) {
        return PaymentFailed.newBuilder().setEventId(UUID.randomUUID()).setOccurredAt(now()).setOrderId(orderId)
                .setReason(PaymentFailureReason.AMOUNT_LIMIT_EXCEEDED).setDetail("test decline").build();
    }
}
