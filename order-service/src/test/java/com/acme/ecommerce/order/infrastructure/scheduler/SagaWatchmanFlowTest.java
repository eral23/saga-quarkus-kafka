package com.acme.ecommerce.order.infrastructure.scheduler;

import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockRejectionReason;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderSagaOrchestrator;
import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.model.OrderSaga;
import com.acme.ecommerce.order.domain.model.OrderStatus;
import com.acme.ecommerce.order.domain.model.SagaStep;
import com.acme.ecommerce.order.infrastructure.messaging.CommandTypes;
import com.acme.ecommerce.order.infrastructure.messaging.inbox.ProcessedEventRepository;
import com.acme.ecommerce.order.infrastructure.messaging.kafka.TestDlqReader;
import com.acme.ecommerce.order.infrastructure.messaging.kafka.TestInventoryEventsProducer;
import com.acme.ecommerce.order.infrastructure.messaging.kafka.TestPaymentEventsProducer;
import com.acme.ecommerce.order.infrastructure.messaging.kafka.TestSagaCommandsReader;
import com.acme.ecommerce.order.infrastructure.messaging.outbox.OutboxEventRepository;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderEntityRepository;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderSagaEntity;
import com.acme.ecommerce.order.infrastructure.persistence.panache.OrderSagaEntityRepository;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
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

/**
 * Prueba la gestión de timeouts con Kafka, simulando el paso del tiempo.
 * La ejecución automática está desactivada en el perfil de pruebas.
 */
@QuarkusTest
class SagaWatchmanFlowTest {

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
    ProcessedEventRepository inbox;

    @Inject
    OrderSagaOrchestrator orchestrator;

    @Inject
    OutboxEventRepository outbox;

    @Test
    void reservingWithoutAnswer_theWatchmanReleasesJustInCase_thenTheOrderIsRejected() {
        UUID orderId = aNewOrder();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        // Sin respuesta de inventory-service.

        watchman.patrol(sixteenMinutesLater());

        // Timeout en la reserva: se libera el stock.
        waitUntil(() -> commands.releaseStockFor(orderId).size() == 1);
        OrderSagaEntity saga = sagaOf(orderId);
        assertEquals(SagaStep.RELEASING_STOCK, saga.getStep());
        assertEquals("timeout: stock", saga.getRejectionReason());
        assertEquals(OrderStatus.PENDING, statusOf(orderId), "rejected only when Inventory confirms");

        inventory.send(orderId.toString(), aStockReleased(orderId));
        waitUntil(() -> statusOf(orderId) == OrderStatus.REJECTED);
        assertEquals(SagaStep.REJECTED, sagaOf(orderId).getStep());
    }

    @Test
    void chargingWithoutAnswer_theWatchmanAsksPagosAgain_andTheAnswerIsWelcome() {
        UUID orderId = aNewOrder();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        inventory.send(orderId.toString(), aStockReserved(orderId));
        waitUntil(() -> commands.chargePaymentFor(orderId).size() == 1);
        // Sin respuesta de payment-service.

        watchman.patrol(sixteenMinutesLater());

        // Se reintenta el cobro.
        waitUntil(() -> commands.chargePaymentFor(orderId).size() == 2);
        OrderSagaEntity saga = sagaOf(orderId);
        assertEquals(SagaStep.CHARGING_PAYMENT, saga.getStep());
        assertEquals(1, saga.getTimeouts(), "the watchman noted its visit");
        assertTrue(commands.releaseStockFor(orderId).isEmpty(), "not giving up yet");

        pagos.send(orderId.toString(), aPaymentCompleted(orderId));
        waitUntil(() -> statusOf(orderId) == OrderStatus.APPROVED);
        assertEquals(0, sagaOf(orderId).getTimeouts(), "a new page starts with no visits");
    }

    @Test
    void chargingWithoutAnswer_afterThreeRetries_theWatchmanGivesUp_andCompensates() {
        UUID orderId = aNewOrder();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        inventory.send(orderId.toString(), aStockReserved(orderId));
        waitUntil(() -> commands.chargePaymentFor(orderId).size() == 1);

        for (int retry = 1; retry <= OrderSaga.MAX_PAYMENT_RETRIES; retry++) {
            watchman.patrol(sixteenMinutesLater());
            int expected = 1 + retry;
            waitUntil(() -> commands.chargePaymentFor(orderId).size() == expected);
        }
        watchman.patrol(sixteenMinutesLater());   // reintentos agotados

        waitUntil(() -> commands.releaseStockFor(orderId).size() == 1);
        assertEquals(1 + OrderSaga.MAX_PAYMENT_RETRIES, commands.chargePaymentFor(orderId).size(),
                "1 + MAX_PAYMENT_RETRIES questions, and no more");
        OrderSagaEntity saga = sagaOf(orderId);
        assertEquals(SagaStep.RELEASING_STOCK, saga.getStep());
        assertEquals("timeout: payment", saga.getRejectionReason());

        inventory.send(orderId.toString(), aStockReleased(orderId));
        waitUntil(() -> statusOf(orderId) == OrderStatus.REJECTED);
    }

    @Test
    void aLateStockRejected_afterTheTimeout_isHarmless_andDoesNotGoToTheDlq() {
        UUID orderId = aNewOrder();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        watchman.patrol(sixteenMinutesLater());
        waitUntil(() -> commands.releaseStockFor(orderId).size() == 1);

        // Respuesta tardía de inventory-service.
        StockRejected late = aStockRejected(orderId);
        inventory.send(orderId.toString(), late);

        // Se ignora por ser tardía.
        waitUntil(() -> processed(late.getEventId()));
        assertTrue(dlq.findInventory(orderId.toString()).isEmpty(), "a late answer is not an alarm");
        assertEquals(SagaStep.RELEASING_STOCK, sagaOf(orderId).getStep());

        inventory.send(orderId.toString(), aStockReleased(orderId));
        waitUntil(() -> statusOf(orderId) == OrderStatus.REJECTED);
        assertEquals("timeout: stock", sagaOf(orderId).getRejectionReason());
    }

    @Test
    void aPageThatMovedAfterTheWatchmanMadeHisList_isLeftAlone() {
        UUID orderId = aNewOrder();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        OrderSagaEntity before = sagaOf(orderId);

        // Corte anterior a la última modificación: no debe reprocesarse.
        Instant cutoffOfAnOldList = before.getUpdatedAt().minusSeconds(1);
        orchestrator.onTimeout(orderId, cutoffOfAnOldList);

        OrderSagaEntity after = sagaOf(orderId);
        assertEquals(SagaStep.RESERVING_STOCK, after.getStep(), "nothing changed");
        assertEquals(0, after.getTimeouts(), "no visit noted");
        assertEquals(before.getVersion(), after.getVersion(), "not even saved");
        assertEquals(0, outboxNotes(orderId, CommandTypes.RELEASE_STOCK), "no 'devuelve' in the outbox");
    }

    // ---------------- Métodos auxiliares ----------------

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
}
