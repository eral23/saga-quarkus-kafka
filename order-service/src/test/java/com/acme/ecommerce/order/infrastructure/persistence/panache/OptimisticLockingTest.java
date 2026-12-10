package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderStatus;
import com.acme.ecommerce.order.domain.port.OrderRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class OptimisticLockingTest {

    @Inject
    OrderService orderService;

    @Inject
    OrderRepository orderRepository;

    @Inject
    OrderEntityRepository entities;

    @Inject
    Clock clock;

    @Test
    void everyChange_bumpsTheVersion() {
        UUID orderId = aNewOrder();
        assertEquals(0, versionOf(orderId));

        QuarkusTransaction.requiringNew().run(() -> {
            Order order = orderRepository.findById(orderId).orElseThrow();
            orderRepository.save(order.approve(clock));
        });

        assertEquals(1, versionOf(orderId));
    }

    @Test
    void twoChangesAtTheSameTime_theSecondOneFails_insteadOfOverwritingTheFirst() {
        UUID orderId = aNewOrder();

        RuntimeException failure = assertThrows(RuntimeException.class, () ->
                QuarkusTransaction.requiringNew().run(() -> {
                    // YO leo el pedido: PENDING, versión 0.
                    Order mine = orderRepository.findById(orderId).orElseThrow();

                    // Mientras tanto, OTRO (otro hilo, otra instancia) lo aprueba y hace COMMIT -> versión 1.
                    QuarkusTransaction.requiringNew().run(() -> {
                        Order theirs = orderRepository.findById(orderId).orElseThrow();
                        orderRepository.save(theirs.approve(clock));
                    });

                    // Yo sigo creyendo que está PENDING, así que el dominio me deja rechazarlo...
                    orderRepository.save(mine.reject(clock));
                    // ...pero al hacer COMMIT: UPDATE ... WHERE id = ? AND version = 0 -> 0 filas -> excepción.
                }));

        assertTrue(causedBy(failure, OptimisticLockException.class), "expected an optimistic lock failure, got: " + failure);
        assertEquals(OrderStatus.APPROVED, statusOf(orderId), "the first change survives, nothing was overwritten");
        assertEquals(1, versionOf(orderId));
    }

    private UUID aNewOrder() {
        return orderService.createOrder(new CreateOrderCommand(UUID.randomUUID(), "PEN",
                List.of(new CreateOrderCommand.Line("SKU-1001", 2, new BigDecimal("49.90"))))).getId();
    }

    private long versionOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> entities.findById(orderId).getVersion());
    }

    private OrderStatus statusOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> entities.findById(orderId).getStatus());
    }

    private static boolean causedBy(Throwable error, Class<? extends Throwable> type) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}
