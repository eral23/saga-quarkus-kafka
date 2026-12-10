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
 * El SERENO (bloque 7c) con Kafka de verdad. Los tests hacen de Inventario y de Pagos, y a veces... NO contestan.
 * En vez de esperar 15 minutos, llaman al sereno a mano: {@code watchman.patrol(ahora + 16 min)}.
 * (En %test la ronda automática está apagada: order.saga.watchman.interval=off.)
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
        // ... e Inventario NO contesta (la orden acabó en su DLQ, por ejemplo).

        watchman.patrol(sixteenMinutesLater());

        // "No sé si apartó" -> "devuelve" (seguro en los dos mundos).
        waitUntil(() -> commands.releaseStockFor(orderId).size() == 1);
        OrderSagaEntity saga = sagaOf(orderId);
        assertEquals(SagaStep.RELEASING_STOCK, saga.getStep());
        assertEquals("timeout: stock", saga.getRejectionReason());
        assertEquals(OrderStatus.PENDING, statusOf(orderId), "rejected only when Inventory confirms");

        inventory.send(orderId.toString(), aStockReleased(orderId));   // devolvió (o dejó una lápida)
        waitUntil(() -> statusOf(orderId) == OrderStatus.REJECTED);
        assertEquals(SagaStep.REJECTED, sagaOf(orderId).getStep());
    }

    @Test
    void chargingWithoutAnswer_theWatchmanAsksPagosAgain_andTheAnswerIsWelcome() {
        UUID orderId = aNewOrder();
        waitUntil(() -> commands.reserveStockFor(orderId).size() == 1);
        inventory.send(orderId.toString(), aStockReserved(orderId));
        waitUntil(() -> commands.chargePaymentFor(orderId).size() == 1);
        // ... y Pagos NO contesta.

        watchman.patrol(sixteenMinutesLater());

        // Rendirse es caro: PREGUNTA OTRA VEZ (Pagos cobra una sola vez por pedido y repite su respuesta).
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

        // Sin números mágicos: las preguntas salen de la REGLA del dominio (OrderSaga.MAX_PAYMENT_RETRIES).
        for (int retry = 1; retry <= OrderSaga.MAX_PAYMENT_RETRIES; retry++) {
            watchman.patrol(sixteenMinutesLater());
            int expected = 1 + retry;
            waitUntil(() -> commands.chargePaymentFor(orderId).size() == expected);
        }
        watchman.patrol(sixteenMinutesLater());   // la visita siguiente: se rinde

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

        // Inventario se despierta y contesta TARDE a la primera orden: "no había stock".
        StockRejected late = aStockRejected(orderId);
        inventory.send(orderId.toString(), late);

        // Antes del bloque 7c era una "contradicción" (-> DLQ). Ahora: tardía, nada que hacer.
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

        // La lista del sereno es una FOTO hecha con un corte ANTERIOR a la última vez que la página se movió
        // (mientras él caminaba, llegó una respuesta). Ana NO se fía de la foto: relee la página y comprueba.
        Instant cutoffOfAnOldList = before.getUpdatedAt().minusSeconds(1);
        orchestrator.onTimeout(orderId, cutoffOfAnOldList);

        OrderSagaEntity after = sagaOf(orderId);
        assertEquals(SagaStep.RESERVING_STOCK, after.getStep(), "nothing changed");
        assertEquals(0, after.getTimeouts(), "no visit noted");
        assertEquals(before.getVersion(), after.getVersion(), "not even saved");
        assertEquals(0, outboxNotes(orderId, CommandTypes.RELEASE_STOCK), "no 'devuelve' in the outbox");
    }

    // ----------------------------------------------------------------- ayudantes

    private long outboxNotes(UUID orderId, String type) {
        return QuarkusTransaction.requiringNew().call(() ->
                outbox.count("aggregateId = ?1 and eventType = ?2", orderId, type));
    }

    /** "Han pasado 16 minutos" (el timeout es de 15): sin esperarlos. */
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
