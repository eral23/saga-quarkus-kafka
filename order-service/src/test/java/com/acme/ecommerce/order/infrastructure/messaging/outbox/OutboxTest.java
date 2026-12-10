package com.acme.ecommerce.order.infrastructure.messaging.outbox;

import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderLine;
import com.acme.ecommerce.order.domain.port.OrderEventPublisher;
import com.acme.ecommerce.order.infrastructure.messaging.EventTypes;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.TransactionalException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@QuarkusTest
class OutboxTest {

    @Inject
    OrderService orderService;

    @Inject
    OrderEventPublisher eventPublisher;

    @Inject
    OutboxEventRepository outbox;

    @Test
    void createOrder_storesTheEventInTheOutbox_andTheRelayPublishesIt() throws InterruptedException {
        Order order = orderService.createOrder(new CreateOrderCommand(UUID.randomUUID(), "PEN",
                List.of(new CreateOrderCommand.Line("SKU-1001", 2, new BigDecimal("49.90")))));

        // 1) El evento está en la bandeja de salida, guardado junto con el pedido.
        OutboxEventEntity stored = findEventOf(order.getId());
        assertEquals(EventTypes.ORDER_CREATED, stored.getEventType());
        assertEquals("Order", stored.getAggregateType());

        // 2) El cartero lo envía a Kafka (en segundo plano) y lo marca como entregado.
        Instant publishedAt = waitUntilPublished(order.getId(), Duration.ofSeconds(15));
        assertNotNull(publishedAt, "the relay should have sent the event to Kafka and marked it as published");
    }

    @Test
    void publishing_withoutATransaction_isRejected() {
        Order order = Order.create(UUID.randomUUID(), "PEN",
                List.of(new OrderLine("SKU-1", 1, new BigDecimal("10.00"))), Clock.systemUTC());

        // MANDATORY: sin la transacción del caso de uso, el Outbox se niega a guardar el evento.
        assertThrows(TransactionalException.class, () -> eventPublisher.publishOrderCreated(order));
    }

    /** Desde el bloque 6e, el pedido deja DOS notas en la bandeja: OrderCreated y el comando ReserveStock. */
    private OutboxEventEntity findEventOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() ->
                outbox.find("aggregateId = ?1 and eventType = ?2", orderId, EventTypes.ORDER_CREATED).singleResult());
    }

    private Instant waitUntilPublished(UUID orderId, Duration timeout) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            Instant publishedAt = findEventOf(orderId).getPublishedAt();
            if (publishedAt != null) {
                return publishedAt;
            }
            Thread.sleep(200);
        }
        return null;
    }
}
