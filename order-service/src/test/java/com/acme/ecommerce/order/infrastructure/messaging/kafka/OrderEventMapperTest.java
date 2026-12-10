package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderLine;
import com.acme.ecommerce.order.events.OrderCreated;
import com.acme.ecommerce.order.events.OrderLineItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class OrderEventMapperTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-11-19T10:00:00Z"), ZoneOffset.UTC);

    private final OrderEventMapper mapper = new OrderEventMapper();

    @Test
    void toOrderCreated_copiesEveryField() {
        UUID eventId = UUID.randomUUID();
        Order order = Order.create(UUID.randomUUID(), "PEN", List.of(
                new OrderLine("SKU-1", 2, new BigDecimal("49.90")),
                new OrderLine("SKU-2", 1, new BigDecimal("15.50"))), FIXED_CLOCK);

        OrderCreated event = mapper.toOrderCreated(order, eventId);

        assertEquals(eventId, event.getEventId());
        assertEquals(order.getCreatedAt(), event.getOccurredAt());
        assertEquals(order.getId(), event.getOrderId());
        assertEquals(order.getCustomerId(), event.getCustomerId());
        assertEquals("PEN", event.getCurrency());
        assertEquals(2, event.getLines().size());

        OrderLineItem first = event.getLines().getFirst();
        assertEquals("SKU-1", first.getProductId());
        assertEquals(2, first.getQuantity());
    }

    @Test
    void toOrderCreated_writesMoneyWithTheFourDecimalsOfTheContract() {
        Order order = Order.create(UUID.randomUUID(), "PEN",
                List.of(new OrderLine("SKU-1", 2, new BigDecimal("49.90"))), FIXED_CLOCK);

        OrderCreated event = mapper.toOrderCreated(order, UUID.randomUUID());

        assertEquals(new BigDecimal("99.8000"), event.getTotalAmount());
        assertEquals(new BigDecimal("49.9000"), event.getLines().getFirst().getUnitPrice());

        // ⚠️ La trampa: para equals(), 99.80 y 99.8000 son DISTINTOS (comparan también la escala).
        assertNotEquals(order.getTotalAmount(), event.getTotalAmount());
        // Para comparar IMPORTES hay que usar compareTo: 0 significa "mismo valor".
        assertEquals(0, order.getTotalAmount().compareTo(event.getTotalAmount()));
    }
}
