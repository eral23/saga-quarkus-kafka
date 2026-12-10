package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalRefundStateException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La página del LIBRO DE DEVOLUCIONES (bloque 7d), sin base de datos ni Kafka: solo las reglas. */
class RefundTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T10:00:00Z"), ZoneOffset.UTC);
    /** 20 minutos después: el sereno encuentra la página parada. */
    private static final Clock LATER = Clock.fixed(Instant.parse("2026-12-07T10:20:00Z"), ZoneOffset.UTC);

    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final String REASON = "late PaymentCompleted after timeout: payment";

    @Test
    void open_startsPending_withNoVisits() {
        Refund refund = Refund.open(ORDER_ID, PAYMENT_ID, REASON, CLOCK);

        assertEquals(RefundStatus.PENDING, refund.getStatus());
        assertEquals(PAYMENT_ID, refund.getPaymentId(), "the payment to give back, as PaymentCompleted announced it");
        assertEquals(0, refund.getTimeouts());
        assertEquals(refund.getCreatedAt(), refund.getUpdatedAt());
        assertFalse(refund.isDone());
    }

    @Test
    void paymentRefunded_closesThePage() {
        Refund pending = Refund.open(ORDER_ID, PAYMENT_ID, REASON, CLOCK);

        Refund done = pending.markDone(PAYMENT_ID, LATER);

        assertEquals(RefundStatus.DONE, done.getStatus());
        assertTrue(done.isDone());
        assertEquals(Instant.parse("2026-12-07T10:20:00Z"), done.getUpdatedAt(), "the page moved");
        assertEquals(RefundStatus.PENDING, pending.getStatus(), "immutable: the old page is untouched");
    }

    @Test
    void aRepeatedPaymentRefunded_changesNothing() {
        Refund done = Refund.open(ORDER_ID, PAYMENT_ID, REASON, CLOCK).markDone(PAYMENT_ID, CLOCK);

        // Pagos repite su respuesta (p. ej. contestó también al reenvío del sereno).
        assertSame(done, done.markDone(PAYMENT_ID, LATER));
    }

    @Test
    void aRefundOfAnotherPayment_isAContradiction() {
        Refund pending = Refund.open(ORDER_ID, PAYMENT_ID, REASON, CLOCK);
        UUID another = UUID.randomUUID();

        IllegalRefundStateException contradiction = assertThrows(IllegalRefundStateException.class,
                () -> pending.markDone(another, LATER));
        assertTrue(contradiction.getMessage().contains("but we asked to refund payment " + PAYMENT_ID));
    }

    @Test
    void theWatchman_neverGivesUp_andRaisesTheAlarm() {
        Refund refund = Refund.open(ORDER_ID, PAYMENT_ID, REASON, CLOCK);

        for (int visit = 1; visit <= Refund.ALARM_AFTER + 1; visit++) {
            refund = refund.onTimeout(LATER);
            assertEquals(RefundStatus.PENDING, refund.getStatus(), "a compensation is never abandoned");
            assertEquals(visit, refund.getTimeouts(), "the watchman notes each visit");
            assertEquals(visit >= Refund.ALARM_AFTER, refund.needsHumanAttention(), "visit " + visit);
        }
    }

    @Test
    void theAnswerAfterSeveralVisits_isWelcome() {
        Refund visitedTwice = Refund.open(ORDER_ID, PAYMENT_ID, REASON, CLOCK).onTimeout(LATER).onTimeout(LATER);

        Refund done = visitedTwice.markDone(PAYMENT_ID, LATER);

        assertEquals(RefundStatus.DONE, done.getStatus());
        assertEquals(0, done.getTimeouts(), "a closed page has no pending visits");
        assertFalse(done.needsHumanAttention());
    }

    @Test
    void isStuck_onlyForPendingPages_thatHaveNotMovedSinceTheCutoff() {
        Refund pending = Refund.open(ORDER_ID, PAYMENT_ID, REASON, CLOCK);   // se movió a las 10:00
        Refund done = pending.markDone(PAYMENT_ID, CLOCK);

        assertTrue(pending.isStuck(Instant.parse("2026-12-07T10:00:01Z")));
        assertFalse(pending.isStuck(Instant.parse("2026-12-07T10:00:00Z")), "not BEFORE the cutoff");
        assertFalse(done.isStuck(Instant.parse("2030-01-01T00:00:00Z")), "DONE pages are never stuck");
        assertSame(done, done.onTimeout(LATER), "and the watchman leaves them alone");
    }
}
