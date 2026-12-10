package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.application.OrderService;
import com.acme.ecommerce.order.domain.model.Refund;
import com.acme.ecommerce.order.domain.model.RefundStatus;
import com.acme.ecommerce.order.domain.port.RefundRepository;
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

/** El archivero del LIBRO DE DEVOLUCIONES (bloque 7d) con PostgreSQL de verdad: V7, la consulta y el orden. */
@QuarkusTest
class RefundRepositoryTest {

    private static final String REASON = "late PaymentCompleted after timeout: payment";

    @Inject
    OrderService orderService;

    @Inject
    RefundRepository refunds;

    @Inject
    RefundEntityRepository entities;

    @Inject
    Clock clock;

    @Test
    void aRefundPage_isRemembered_acrossTransactions() {
        UUID orderId = aNewOrder();
        UUID paymentId = UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> refunds.save(Refund.open(orderId, paymentId, REASON, clock)));

        Refund stored = QuarkusTransaction.requiringNew().call(() -> refunds.findByOrderId(orderId).orElseThrow());
        assertEquals(RefundStatus.PENDING, stored.getStatus());
        assertEquals(paymentId, stored.getPaymentId());
        assertEquals(REASON, stored.getReason());
        assertEquals(0, stored.getTimeouts());
    }

    @Test
    void visitsAndDone_areSaved_andBumpTheVersion() {
        UUID orderId = aNewOrder();
        UUID paymentId = UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> refunds.save(Refund.open(orderId, paymentId, REASON, clock)));

        QuarkusTransaction.requiringNew().run(() ->
                refunds.save(refunds.findByOrderId(orderId).orElseThrow().onTimeout(clock).onTimeout(clock)));
        RefundEntity visited = QuarkusTransaction.requiringNew().call(() -> entities.findById(orderId));
        assertEquals(2, visited.getTimeouts(), "the watchman's visits (column timeouts)");
        assertEquals(1, visited.getVersion(), "one UPDATE (optimistic locking)");

        QuarkusTransaction.requiringNew().run(() ->
                refunds.save(refunds.findByOrderId(orderId).orElseThrow().markDone(paymentId, clock)));
        RefundEntity done = QuarkusTransaction.requiringNew().call(() -> entities.findById(orderId));
        assertEquals(RefundStatus.DONE, done.getStatus());
        assertEquals(2, done.getVersion());
    }

    @Test
    void findStuck_returnsOnlyPendingRefunds_thatHaveNotMoved_oldestFirst() {
        UUID pending = aNewOrder();
        UUID done = aNewOrder();
        QuarkusTransaction.requiringNew().run(() -> {
            refunds.save(Refund.open(pending, UUID.randomUUID(), REASON, clock));
            UUID donePayment = UUID.randomUUID();
            refunds.save(Refund.open(done, donePayment, REASON, clock).markDone(donePayment, clock));
        });

        // "Dentro de una hora": todo lo que esté PENDING ahora estará parado.
        Instant inOneHour = clock.instant().plusSeconds(3600);
        List<Refund> stuck = QuarkusTransaction.requiringNew().call(() -> refunds.findStuck(inOneHour, 1000));
        List<UUID> ids = stuck.stream().map(Refund::getOrderId).toList();

        assertTrue(ids.contains(pending), "a PENDING refund that has not moved");
        assertFalse(ids.contains(done), "DONE refunds are never stuck");
        assertTrue(stuck.stream().noneMatch(Refund::isDone));
        for (int i = 1; i < stuck.size(); i++) {
            assertFalse(stuck.get(i).getUpdatedAt().isBefore(stuck.get(i - 1).getUpdatedAt()), "oldest first");
        }

        // Con un corte en el PASADO, el nuestro (recién abierto) no está parado.
        Instant aMinuteAgo = clock.instant().minusSeconds(60);
        List<UUID> notYet = QuarkusTransaction.requiringNew().call(() ->
                refunds.findStuck(aMinuteAgo, 1000).stream().map(Refund::getOrderId).toList());
        assertFalse(notYet.contains(pending));
    }

    private UUID aNewOrder() {
        return orderService.createOrder(new CreateOrderCommand(UUID.randomUUID(), "PEN",
                List.of(new CreateOrderCommand.Line("SKU-1001", 2, new BigDecimal("49.90"))))).getId();
    }
}
