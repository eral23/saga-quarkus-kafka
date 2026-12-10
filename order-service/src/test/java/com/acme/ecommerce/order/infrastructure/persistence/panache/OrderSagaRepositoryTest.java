package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.model.OrderSaga;
import com.acme.ecommerce.order.domain.model.SagaStep;
import com.acme.ecommerce.order.domain.port.OrderSagaRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class OrderSagaRepositoryTest {

    @Inject
    OrderService orderService;

    @Inject
    OrderSagaRepository sagas;

    @Inject
    OrderSagaEntityRepository entities;

    @Inject
    Clock clock;

    @Test
    void creatingAnOrder_opensItsPageInTheNotebook() {
        UUID orderId = aNewOrder();

        // createOrder arranca la saga en SU MISMA transacción (bloque 6e-2).
        OrderSagaEntity stored = QuarkusTransaction.requiringNew().call(() -> entities.findById(orderId));
        assertEquals(SagaStep.RESERVING_STOCK, stored.getStep());
        assertEquals(0, stored.getVersion());
    }

    @Test
    void theSagaRemembersItsStep_acrossTransactions() {
        UUID orderId = aNewOrder();

        // Otra transacción (como si fuera otro mensaje, otro hilo... u Order Service reiniciado):
        QuarkusTransaction.requiringNew().run(() -> {
            OrderSaga reserving = sagas.findByOrderId(orderId).orElseThrow();
            assertEquals(SagaStep.RESERVING_STOCK, reserving.getStep());
            sagas.save(reserving.onStockReserved(clock).saga());
        });

        OrderSagaEntity stored = QuarkusTransaction.requiringNew().call(() -> entities.findById(orderId));
        assertEquals(SagaStep.CHARGING_PAYMENT, stored.getStep());
        assertEquals(1, stored.getVersion(), "every change bumps the version (optimistic locking)");
    }

    @Test
    void theWatchmansVisits_areRemembered() {
        UUID orderId = aNewOrder();

        QuarkusTransaction.requiringNew().run(() -> {
            OrderSaga charging = sagas.findByOrderId(orderId).orElseThrow().onStockReserved(clock).saga();
            sagas.save(charging.onTimeout(clock).saga().onTimeout(clock).saga());   // dos visitas del sereno
        });

        OrderSaga stored = QuarkusTransaction.requiringNew().call(() -> sagas.findByOrderId(orderId).orElseThrow());
        assertEquals(SagaStep.CHARGING_PAYMENT, stored.getStep());
        assertEquals(2, stored.getTimeouts(), "column timeouts (V6)");
    }

    @Test
    void findStuck_returnsOnlyOpenSagas_thatHaveNotMoved_oldestFirst() {
        UUID open = aNewOrder();       // se queda en RESERVING_STOCK
        UUID finished = aNewOrder();
        QuarkusTransaction.requiringNew().run(() -> {
            OrderSaga reserving = sagas.findByOrderId(finished).orElseThrow();
            sagas.save(reserving.onStockReserved(clock).saga().onPaymentCompleted(clock).saga());   // APPROVED
        });

        // "Dentro de una hora": todo lo que esté abierto ahora estará parado.
        Instant inOneHour = clock.instant().plusSeconds(3600);
        List<OrderSaga> stuck = QuarkusTransaction.requiringNew().call(() -> sagas.findStuck(inOneHour, 1000));
        List<UUID> ids = stuck.stream().map(OrderSaga::getOrderId).toList();

        assertTrue(ids.contains(open), "an open saga that has not moved");
        assertFalse(ids.contains(finished), "finished sagas are never stuck");
        assertTrue(stuck.stream().noneMatch(OrderSaga::isFinished));
        for (int i = 1; i < stuck.size(); i++) {
            assertFalse(stuck.get(i).getUpdatedAt().isBefore(stuck.get(i - 1).getUpdatedAt()), "oldest first");
        }

        // Con un corte en el PASADO, la nuestra (recién movida) no está parada.
        Instant aMinuteAgo = clock.instant().minusSeconds(60);
        List<UUID> notYet = QuarkusTransaction.requiringNew().call(() ->
                sagas.findStuck(aMinuteAgo, 1000).stream().map(OrderSaga::getOrderId).toList());
        assertFalse(notYet.contains(open));
    }

    private UUID aNewOrder() {
        return orderService.createOrder(new CreateOrderCommand(UUID.randomUUID(), "PEN",
                List.of(new CreateOrderCommand.Line("SKU-1001", 2, new BigDecimal("49.90"))))).getId();
    }
}
