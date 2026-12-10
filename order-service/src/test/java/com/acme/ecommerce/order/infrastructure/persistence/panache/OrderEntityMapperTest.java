package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderLine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class OrderEntityMapperTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-11-19T10:00:00Z"), ZoneOffset.UTC);

    private final OrderEntityMapper mapper = new OrderEntityMapper();

    @Test
    void toEntity_thenToDomain_keepsEveryField() {
        Order original = Order.create(UUID.randomUUID(), "PEN", List.of(
                new OrderLine("SKU-1", 2, new BigDecimal("49.90")),
                new OrderLine("SKU-2", 1, new BigDecimal("15.50"))), FIXED_CLOCK);

        OrderEntity entity = mapper.toEntity(original);
        Order restored = mapper.toDomain(entity);

        assertEquals(original.getId(), restored.getId());
        assertEquals(original.getCustomerId(), restored.getCustomerId());
        assertEquals(original.getCurrency(), restored.getCurrency());
        assertEquals(original.getStatus(), restored.getStatus());
        assertEquals(original.getTotalAmount(), restored.getTotalAmount());
        assertEquals(original.getCreatedAt(), restored.getCreatedAt());
        assertEquals(original.getUpdatedAt(), restored.getUpdatedAt());
        assertEquals(original.getLines(), restored.getLines());
    }

    @Test
    void toEntity_linksEveryLineToItsOrder() {
        Order order = Order.create(UUID.randomUUID(), "PEN",
                List.of(new OrderLine("SKU-1", 1, new BigDecimal("10.00"))), FIXED_CLOCK);

        OrderEntity entity = mapper.toEntity(order);

        assertEquals(1, entity.getLines().size());
        assertSame(entity, entity.getLines().getFirst().getOrder());
    }
}
