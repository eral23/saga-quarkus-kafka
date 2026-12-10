package com.acme.ecommerce.payment.domain.model;

import com.acme.ecommerce.payment.domain.exception.IllegalRefundException;
import com.acme.ecommerce.payment.domain.exception.InvalidPaymentException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneOffset.UTC);
    private static final Clock REFUND_CLOCK = Clock.fixed(Instant.parse("2026-11-20T10:30:00Z"), ZoneOffset.UTC);
    private static final BigDecimal LIMIT = new BigDecimal("5000");

    @Test
    void charge_createsACompletedPaymentForTheOrder() {
        UUID orderId = UUID.randomUUID();

        Payment payment = Payment.charge(orderId, UUID.randomUUID(), new BigDecimal("115.3000"), "PEN", LIMIT, FIXED_CLOCK);

        assertEquals(orderId, payment.getOrderId());
        assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
        assertEquals(Optional.empty(), payment.getDeclineReason());
        assertEquals(0, new BigDecimal("115.30").compareTo(payment.getAmount()));   // compareTo ignora la escala
        assertEquals("PEN", payment.getCurrency().getCurrencyCode());
        assertEquals(FIXED_CLOCK.instant(), payment.getCreatedAt());
    }

    @Test
    void charge_overTheLimit_isDeclined_withoutAnException() {
        // Un rechazo de negocio no lanza una excepción.
        Payment payment = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("5000.0001"), "PEN",
                LIMIT, FIXED_CLOCK);

        assertEquals(PaymentStatus.FAILED, payment.getStatus());
        assertEquals(Optional.of(DeclineReason.AMOUNT_LIMIT_EXCEEDED), payment.getDeclineReason());
        assertFalse(payment.isCompleted());
    }

    @Test
    void charge_exactlyTheLimit_isCompleted() {
        // El límite se compara sin tener en cuenta la escala.
        Payment payment = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("5000.0000"), "PEN",
                LIMIT, FIXED_CLOCK);

        assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
    }

    @Test
    void charge_rejectsANonPositiveAmount() {
        assertThrows(InvalidPaymentException.class,
                () -> Payment.charge(UUID.randomUUID(), UUID.randomUUID(), BigDecimal.ZERO, "PEN", LIMIT, FIXED_CLOCK));
    }

    @Test
    void charge_rejectsAnUnknownCurrency() {
        assertThrows(InvalidPaymentException.class,
                () -> Payment.charge(UUID.randomUUID(), UUID.randomUUID(), BigDecimal.TEN, "XYZ", LIMIT, FIXED_CLOCK));
    }

    @Test
    void brokenDataWins_evenOverTheLimit() {
        // La validación de los datos precede a la regla de negocio.
        assertThrows(InvalidPaymentException.class,
                () -> Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("9999"), "XYZ", LIMIT, FIXED_CLOCK));
    }

    // ---------------- Reembolsos ----------------

    @Test
    void refund_aCompletedPayment_givesTheMoneyBack() {
        Payment charged = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("99.8000"), "PEN",
                LIMIT, FIXED_CLOCK);

        Payment refunded = charged.refund(charged.getId(), REFUND_CLOCK);

        assertEquals(PaymentStatus.REFUNDED, refunded.getStatus(), "the money is back in the customer's account");
        assertTrue(refunded.isRefunded());
        assertEquals(Optional.of(REFUND_CLOCK.instant()), refunded.getRefundedAt());
        assertEquals(charged.getId(), refunded.getId(), "the SAME payment, now refunded");
        assertEquals(0, charged.getAmount().compareTo(refunded.getAmount()), "whoever charged knows how much");
        assertEquals(FIXED_CLOCK.instant(), refunded.getCreatedAt(), "when it was charged does not change");
        assertEquals(PaymentStatus.COMPLETED, charged.getStatus(), "immutable: the original is untouched");
    }

    @Test
    void refund_twice_doesNotGiveTheMoneyBackTwice() {
        Payment charged = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("99.8000"), "PEN",
                LIMIT, FIXED_CLOCK);
        Payment refunded = charged.refund(charged.getId(), REFUND_CLOCK);

        Payment again = refunded.refund(charged.getId(), Clock.offset(REFUND_CLOCK, Duration.ofMinutes(5)));

        assertSame(refunded, again, "already refunded: nothing to do (the service repeats the answer)");
        assertEquals(Optional.of(REFUND_CLOCK.instant()), again.getRefundedAt(), "the FIRST refund time stays");
    }

    @Test
    void refund_aFailedPayment_isAContradiction() {
        Payment declined = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("6000.0000"), "PEN",
                LIMIT, FIXED_CLOCK);

        assertThrows(IllegalRefundException.class, () -> declined.refund(declined.getId(), REFUND_CLOCK));
    }

    @Test
    void refund_withAnotherPaymentId_isAContradiction() {
        Payment charged = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("99.8000"), "PEN",
                LIMIT, FIXED_CLOCK);

        assertThrows(IllegalRefundException.class, () -> charged.refund(UUID.randomUUID(), REFUND_CLOCK));
    }
}
