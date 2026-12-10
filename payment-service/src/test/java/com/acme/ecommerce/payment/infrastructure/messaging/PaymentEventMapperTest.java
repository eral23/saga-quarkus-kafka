package com.acme.ecommerce.payment.infrastructure.messaging;

import com.acme.ecommerce.payment.domain.model.Payment;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentFailureReason;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentEventMapperTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneOffset.UTC);
    private static final BigDecimal LIMIT = new BigDecimal("5000");

    private final PaymentEventMapper mapper = new PaymentEventMapper();

    @Test
    void aCompletedPayment_becomesPaymentCompleted_withMoneyAt4Decimals() {
        Payment payment = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("115.3"), "PEN", LIMIT, FIXED_CLOCK);
        UUID eventId = UUID.randomUUID();

        PaymentCompleted event = mapper.toPaymentCompleted(payment, eventId);

        assertEquals(eventId, event.getEventId());
        assertEquals(payment.getId(), event.getPaymentId());
        assertEquals(payment.getOrderId(), event.getOrderId());
        assertEquals(new BigDecimal("115.3000"), event.getAmount());   // aquí SÍ equals: comprobamos la escala exacta
        assertEquals("PEN", event.getCurrency());
        assertEquals(FIXED_CLOCK.instant(), event.getOccurredAt());
    }

    @Test
    void aDeclinedPayment_becomesPaymentFailed_withTheContractReason() {
        Payment payment = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("6000.0000"), "PEN", LIMIT, FIXED_CLOCK);

        PaymentFailed event = mapper.toPaymentFailed(payment, UUID.randomUUID());

        assertEquals(payment.getOrderId(), event.getOrderId());
        assertEquals(PaymentFailureReason.AMOUNT_LIMIT_EXCEEDED, event.getReason());
        assertTrue(event.getDetail().contains("6000.0000 PEN"), "detail is for humans: " + event.getDetail());
    }

    @Test
    void theWrongEventForThePayment_isAProgrammingError() {
        Payment completed = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), BigDecimal.TEN, "PEN", LIMIT, FIXED_CLOCK);
        Payment declined = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("9999"), "PEN", LIMIT, FIXED_CLOCK);

        assertThrows(IllegalArgumentException.class, () -> mapper.toPaymentFailed(completed, UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class, () -> mapper.toPaymentCompleted(declined, UUID.randomUUID()));
    }
}
