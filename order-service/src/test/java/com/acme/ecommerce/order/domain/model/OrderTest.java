package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalOrderStateException;
import com.acme.ecommerce.order.domain.exception.InvalidOrderException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrderTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-11-18T10:00:00Z"), ZoneOffset.UTC);
    private static final UUID CUSTOMER = UUID.randomUUID();

    @Test
    void create_computesTotal_normalizesScale_andStartsPending() {
        Order order = Order.create(CUSTOMER, "PEN", List.of(
                new OrderLine("SKU-1", 2, new BigDecimal("49.9")),
                new OrderLine("SKU-2", 1, new BigDecimal("15.50"))), FIXED_CLOCK);

        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(new BigDecimal("115.30"), order.getTotalAmount());
        assertEquals(new BigDecimal("49.90"), order.getLines().getFirst().unitPrice());
        assertEquals(FIXED_CLOCK.instant(), order.getCreatedAt());
    }

    @Test
    void create_rejectsDuplicatedProducts() {
        List<OrderLine> lines = List.of(
                new OrderLine("SKU-1", 1, BigDecimal.TEN),
                new OrderLine("SKU-1", 3, BigDecimal.TEN));

        assertThrows(InvalidOrderException.class, () -> Order.create(CUSTOMER, "PEN", lines, FIXED_CLOCK));
    }

    @Test
    void create_rejectsMoreDecimalsThanTheCurrencyAllows() {
        List<OrderLine> lines = List.of(new OrderLine("SKU-1", 1, new BigDecimal("100.5")));

        assertThrows(InvalidOrderException.class, () -> Order.create(CUSTOMER, "JPY", lines, FIXED_CLOCK));
    }

    @Test
    void create_rejectsUnknownCurrency() {
        List<OrderLine> lines = List.of(new OrderLine("SKU-1", 1, BigDecimal.ONE));

        assertThrows(InvalidOrderException.class, () -> Order.create(CUSTOMER, "ZZZ", lines, FIXED_CLOCK));
    }

    @Test
    void restore_keepsStoredData_andNormalizesScaleToTheCurrency() {
        UUID id = UUID.randomUUID();
        Instant createdAt = Instant.parse("2025-01-10T08:00:00Z");
        Instant updatedAt = Instant.parse("2025-01-10T08:05:00Z");

        Order order = Order.restore(id, CUSTOMER, "PEN",
                List.of(new OrderLine("SKU-1", 2, new BigDecimal("49.9000"))),
                new BigDecimal("99.8000"), OrderStatus.APPROVED, createdAt, updatedAt);

        assertEquals(id, order.getId());
        assertEquals(OrderStatus.APPROVED, order.getStatus());
        assertEquals(createdAt, order.getCreatedAt());
        assertEquals(updatedAt, order.getUpdatedAt());
        assertEquals(new BigDecimal("99.80"), order.getTotalAmount());
        assertEquals(new BigDecimal("49.90"), order.getLines().getFirst().unitPrice());
    }

    // ---------------- Saga: transiciones de estado ----------------

    private static final Clock LATER = Clock.fixed(Instant.parse("2026-11-18T10:00:05Z"), ZoneOffset.UTC);

    @Test
    void approve_movesAPendingOrderToApproved_andTouchesOnlyStatusAndUpdatedAt() {
        Order pending = aPendingOrder();

        Order approved = pending.approve(LATER);

        assertEquals(OrderStatus.APPROVED, approved.getStatus());
        assertEquals(LATER.instant(), approved.getUpdatedAt());
        assertEquals(pending.getId(), approved.getId());
        assertEquals(pending.getCreatedAt(), approved.getCreatedAt());
        assertEquals(pending.getTotalAmount(), approved.getTotalAmount());
        assertEquals(OrderStatus.PENDING, pending.getStatus(), "immutable: the original order does not change");
    }

    @Test
    void reject_movesAPendingOrderToRejected() {
        Order rejected = aPendingOrder().reject(LATER);

        assertEquals(OrderStatus.REJECTED, rejected.getStatus());
        assertEquals(LATER.instant(), rejected.getUpdatedAt());
    }

    @Test
    void theSameNewsTwice_changesNothing() {
        Order approved = aPendingOrder().approve(FIXED_CLOCK);

        Order again = approved.approve(LATER);

        assertSame(approved, again, "idempotent: no new state, no new updatedAt");
    }

    @Test
    void aFinishedOrder_cannotChangeItsMind() {
        Order approved = aPendingOrder().approve(FIXED_CLOCK);
        Order rejected = aPendingOrder().reject(FIXED_CLOCK);

        IllegalOrderStateException e = assertThrows(IllegalOrderStateException.class, () -> approved.reject(LATER));
        assertEquals(OrderStatus.APPROVED, e.getCurrentStatus());
        assertEquals(OrderStatus.REJECTED, e.getRequestedStatus());
        assertThrows(IllegalOrderStateException.class, () -> rejected.approve(LATER));
    }

    @Test
    void aCancelledOrder_isNotApprovedByALatePayment() {
        Order cancelled = Order.restore(UUID.randomUUID(), CUSTOMER, "PEN",
                List.of(new OrderLine("SKU-1", 1, BigDecimal.TEN)), BigDecimal.TEN,
                OrderStatus.CANCELLED, Instant.EPOCH, Instant.EPOCH);

        assertThrows(IllegalOrderStateException.class, () -> cancelled.approve(LATER));
    }

    private static Order aPendingOrder() {
        return Order.create(CUSTOMER, "PEN", List.of(new OrderLine("SKU-1", 2, new BigDecimal("49.90"))), FIXED_CLOCK);
    }

    @Test
    void restore_doesNotRoundAwayRealDecimals() {
        List<OrderLine> lines = List.of(new OrderLine("SKU-1", 1, new BigDecimal("49.9050")));

        assertThrows(ArithmeticException.class, () -> Order.restore(UUID.randomUUID(), CUSTOMER, "PEN", lines,
                new BigDecimal("49.9050"), OrderStatus.PENDING, Instant.EPOCH, Instant.EPOCH));
    }
}
