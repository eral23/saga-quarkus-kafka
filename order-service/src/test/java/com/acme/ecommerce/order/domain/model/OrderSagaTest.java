package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalSagaTransitionException;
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

class OrderSagaTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void start_reservesTheStockFirst() {
        SagaTransition started = OrderSaga.start(UUID.randomUUID(), CLOCK);

        assertEquals(SagaStep.RESERVING_STOCK, started.saga().getStep());
        assertEquals(SagaAction.RESERVE_STOCK, started.action());
        assertFalse(started.saga().isFinished());
    }

    @Test
    void happyPath_reserve_thenCharge_thenApprove() {
        OrderSaga reserving = OrderSaga.start(UUID.randomUUID(), CLOCK).saga();

        SagaTransition reserved = reserving.onStockReserved(CLOCK);
        assertEquals(SagaStep.CHARGING_PAYMENT, reserved.saga().getStep());
        assertEquals(SagaAction.CHARGE_PAYMENT, reserved.action(), "the pivot (charging) goes LAST");

        SagaTransition paid = reserved.saga().onPaymentCompleted(CLOCK);
        assertEquals(SagaStep.APPROVED, paid.saga().getStep());
        assertEquals(SagaAction.APPROVE_ORDER, paid.action());
        assertTrue(paid.saga().isFinished());
    }

    @Test
    void noStock_rejectsTheOrder_withNothingToCompensate() {
        OrderSaga reserving = OrderSaga.start(UUID.randomUUID(), CLOCK).saga();

        SagaTransition rejected = reserving.onStockRejected("OUT_OF_STOCK", CLOCK);

        assertEquals(SagaStep.REJECTED, rejected.saga().getStep());
        assertEquals(SagaAction.REJECT_ORDER, rejected.action(), "nothing was done yet: nothing to undo");
        assertEquals("stock: OUT_OF_STOCK", rejected.saga().getRejectionReason().orElseThrow());
    }

    @Test
    void paymentFailed_compensates_byReleasingTheStock_thenRejects() {
        OrderSaga charging = OrderSaga.start(UUID.randomUUID(), CLOCK).saga().onStockReserved(CLOCK).saga();

        SagaTransition failed = charging.onPaymentFailed("AMOUNT_LIMIT_EXCEEDED", CLOCK);
        assertEquals(SagaStep.RELEASING_STOCK, failed.saga().getStep());
        assertEquals(SagaAction.RELEASE_STOCK, failed.action(), "undo what WAS done: the reservation");
        assertFalse(failed.saga().isFinished(), "not finished until the stock is back on the shelf");

        SagaTransition released = failed.saga().onStockReleased(CLOCK);
        assertEquals(SagaStep.REJECTED, released.saga().getStep());
        assertEquals(SagaAction.REJECT_ORDER, released.action());
        assertEquals("payment: AMOUNT_LIMIT_EXCEEDED", released.saga().getRejectionReason().orElseThrow(),
                "the reason survives the compensation");
    }

    @Test
    void repeatedNews_changesNothing_andDoesNothing() {
        OrderSaga charging = OrderSaga.start(UUID.randomUUID(), CLOCK).saga().onStockReserved(CLOCK).saga();

        // Inventario repite su StockReserved (otro eventId): NO hay que cobrar dos veces.
        SagaTransition repeated = charging.onStockReserved(CLOCK);

        assertSame(charging, repeated.saga());
        assertEquals(SagaAction.NONE, repeated.action());
        assertFalse(repeated.hasAction());
    }

    @Test
    void contradictoryNews_isRefused() {
        OrderSaga reserving = OrderSaga.start(UUID.randomUUID(), CLOCK).saga();
        OrderSaga approved = reserving.onStockReserved(CLOCK).saga().onPaymentCompleted(CLOCK).saga();

        // Un cobro que NUNCA pedimos (aún estamos reservando).
        IllegalSagaTransitionException unasked = assertThrows(IllegalSagaTransitionException.class,
                () -> reserving.onPaymentCompleted(CLOCK));
        assertTrue(unasked.getMessage().contains("cannot accept PaymentCompleted in step RESERVING_STOCK"));

        // Alguien devuelve el stock de un pedido YA aprobado.
        assertThrows(IllegalSagaTransitionException.class, () -> approved.onStockReleased(CLOCK));
    }

    @Test
    void aLatePayment_whileReleasing_asksForARefund_andLeavesThePageAlone() {
        OrderSaga charging = OrderSaga.start(UUID.randomUUID(), CLOCK).saga().onStockReserved(CLOCK).saga();
        OrderSaga releasing = charging;
        for (int visit = 0; visit <= OrderSaga.MAX_PAYMENT_RETRIES; visit++) {
            releasing = releasing.onTimeout(LATER).saga();   // 3 preguntas y, a la 4ª visita, se rinde
        }
        assertEquals(SagaStep.RELEASING_STOCK, releasing.getStep());

        // Rosa: el sereno se rindió... y ahora llega "cobrados 99,80". Bloque 7d: el dinero tiene que volver.
        SagaTransition late = releasing.onPaymentCompleted(LATER);

        assertEquals(SagaAction.REFUND_PAYMENT, late.action());
        assertSame(releasing, late.saga(), "the page does not move: the order keeps going towards REJECTED");
    }

    @Test
    void aLatePayment_afterTheOrderWasRejected_alsoAsksForARefund() {
        OrderSaga rejected = OrderSaga.start(UUID.randomUUID(), CLOCK).saga()
                .onTimeout(LATER).saga()        // reservando sin respuesta -> devuelve por si acaso
                .onStockReleased(LATER).saga(); // -> REJECTED
        assertEquals(SagaStep.REJECTED, rejected.getStep());

        SagaTransition late = rejected.onPaymentCompleted(LATER);

        assertEquals(SagaAction.REFUND_PAYMENT, late.action(), "a finished page can still ask for the money back");
        assertSame(rejected, late.saga(), "REJECTED stays REJECTED (the roof): the refund goes to ANOTHER notebook");
    }

    // ------------------------------------------------------------------ bloque 7c: el SERENO (timeouts)

    /** 20 minutos después: la hora a la que el sereno encuentra la página parada. */
    private static final Clock LATER = Clock.fixed(Instant.parse("2026-11-26T10:20:00Z"), ZoneOffset.UTC);

    @Test
    void timeoutWhileReserving_releasesJustInCase_becauseItIsSafeInBothWorlds() {
        OrderSaga reserving = OrderSaga.start(UUID.randomUUID(), CLOCK).saga();

        SagaTransition timedOut = reserving.onTimeout(LATER);

        assertEquals(SagaStep.RELEASING_STOCK, timedOut.saga().getStep());
        assertEquals(SagaAction.RELEASE_STOCK, timedOut.action(), "no sé si apartó: 'devuelve' es seguro en los dos mundos");
        assertEquals("timeout: stock", timedOut.saga().getRejectionReason().orElseThrow());
        assertEquals(Instant.parse("2026-11-26T10:20:00Z"), timedOut.saga().getUpdatedAt(), "the page moved");

        // Cuando Inventario confirma (devolvió algo o dejó una lápida), el pedido se rechaza con ese motivo.
        SagaTransition released = timedOut.saga().onStockReleased(LATER);
        assertEquals(SagaStep.REJECTED, released.saga().getStep());
        assertEquals("timeout: stock", released.saga().getRejectionReason().orElseThrow());
    }

    @Test
    void timeoutWhileCharging_asksPagosAgain_threeTimes_thenGivesUp() {
        OrderSaga saga = OrderSaga.start(UUID.randomUUID(), CLOCK).saga().onStockReserved(CLOCK).saga();

        // Rendirse es CARO (si sí cobró, habría que reembolsar): primero pregunta otra vez.
        for (int visit = 1; visit <= OrderSaga.MAX_PAYMENT_RETRIES; visit++) {
            SagaTransition askAgain = saga.onTimeout(LATER);
            assertEquals(SagaStep.CHARGING_PAYMENT, askAgain.saga().getStep(), "still charging at visit " + visit);
            assertEquals(SagaAction.CHARGE_PAYMENT, askAgain.action(), "ask Pagos again (it charges once per order)");
            assertEquals(visit, askAgain.saga().getTimeouts(), "the watchman notes each visit");
            saga = askAgain.saga();
        }

        SagaTransition givesUp = saga.onTimeout(LATER);
        assertEquals(SagaStep.RELEASING_STOCK, givesUp.saga().getStep());
        assertEquals(SagaAction.RELEASE_STOCK, givesUp.action());
        assertEquals("timeout: payment", givesUp.saga().getRejectionReason().orElseThrow());
        assertEquals(0, givesUp.saga().getTimeouts(), "a new page starts with no visits");
    }

    @Test
    void anAnswerAfterAskingAgain_isWelcome() {
        OrderSaga askedAgain = OrderSaga.start(UUID.randomUUID(), CLOCK).saga()
                .onStockReserved(CLOCK).saga()
                .onTimeout(LATER).saga();

        SagaTransition paid = askedAgain.onPaymentCompleted(LATER);

        assertEquals(SagaStep.APPROVED, paid.saga().getStep());
        assertEquals(SagaAction.APPROVE_ORDER, paid.action());
    }

    @Test
    void timeoutWhileReleasing_neverGivesUp_andRaisesTheAlarm() {
        OrderSaga saga = OrderSaga.start(UUID.randomUUID(), CLOCK).saga()
                .onStockReserved(CLOCK).saga()
                .onPaymentFailed("AMOUNT_LIMIT_EXCEEDED", CLOCK).saga();

        for (int visit = 1; visit <= OrderSaga.RELEASE_ALARM_AFTER + 1; visit++) {
            SagaTransition again = saga.onTimeout(LATER);
            assertEquals(SagaStep.RELEASING_STOCK, again.saga().getStep(), "a compensation is never abandoned");
            assertEquals(SagaAction.RELEASE_STOCK, again.action(), "'devuelve' twice does nothing: safe to repeat");
            assertEquals("payment: AMOUNT_LIMIT_EXCEEDED", again.saga().getRejectionReason().orElseThrow());
            assertEquals(visit >= OrderSaga.RELEASE_ALARM_AFTER, again.saga().needsHumanAttention(), "visit " + visit);
            saga = again.saga();
        }
    }

    @Test
    void finishedSagas_ignoreTheWatchman() {
        OrderSaga approved = OrderSaga.start(UUID.randomUUID(), CLOCK).saga()
                .onStockReserved(CLOCK).saga().onPaymentCompleted(CLOCK).saga();

        SagaTransition nothing = approved.onTimeout(LATER);

        assertSame(approved, nothing.saga());
        assertEquals(SagaAction.NONE, nothing.action());
    }

    @Test
    void isStuck_onlyForOpenPages_thatHaveNotMovedSinceTheCutoff() {
        OrderSaga reserving = OrderSaga.start(UUID.randomUUID(), CLOCK).saga();   // se movió a las 10:00
        OrderSaga approved = reserving.onStockReserved(CLOCK).saga().onPaymentCompleted(CLOCK).saga();

        assertTrue(reserving.isStuck(Instant.parse("2026-11-26T10:00:01Z")));
        assertFalse(reserving.isStuck(Instant.parse("2026-11-26T10:00:00Z")), "not BEFORE the cutoff");
        assertFalse(approved.isStuck(Instant.parse("2030-01-01T00:00:00Z")), "finished pages are never stuck");
    }

    @Test
    void aLateStockRejected_afterTheWatchmanGaveUp_isHarmless() {
        // Antes del sereno esto era una contradicción. Ahora puede pasar: el sereno pidió devolver el stock
        // y DESPUÉS llegó, tarde, el "no había stock". No se apartó nada: nada que hacer (y nada de DLQ).
        OrderSaga releasing = OrderSaga.start(UUID.randomUUID(), CLOCK).saga().onTimeout(LATER).saga();

        SagaTransition late = releasing.onStockRejected("OUT_OF_STOCK", LATER);

        assertSame(releasing, late.saga());
        assertEquals(SagaAction.NONE, late.action());
    }
}
