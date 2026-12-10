package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalRefundStateException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Una página del LIBRO DE DEVOLUCIONES de Order Service (bloque 7d): "a este pedido le pedimos a Pagos que
 * devuelva este cobro". Se abre cuando llega un PaymentCompleted TARDÍO (el sereno ya se había rendido y el
 * pedido se está rechazando): el dinero del cliente tiene que volver.
 *
 * <pre>
 *   open --> PENDING --PaymentRefunded--> DONE
 *              |  ^
 *              +--+  el sereno: "¿aún sin respuesta?" -> reenvía RefundPayment (+1 visita). NUNCA se rinde.
 * </pre>
 *
 * Es una COMPENSACIÓN, como devolver el stock: nunca se abandona. A partir de {@value #ALARM_AFTER} visitas
 * sin respuesta, {@link #needsHumanAttention()}. Inmutable, como OrderSaga: cada cambio devuelve una página NUEVA.
 * <p>
 * Ojo: este libro NO dice "REFUNDED". Esa palabra es de Pagos (su recibo). Aquí solo: PENDING o DONE.
 */
public final class Refund {

    /** A partir de cuántas visitas del sereno sin respuesta hay que avisar a un humano (igual que al devolver stock). */
    public static final int ALARM_AFTER = 3;

    private final UUID orderId;
    private final UUID paymentId;       // el cobro que hay que devolver (lo anunció PaymentCompleted)
    private final RefundStatus status;
    private final String reason;        // por qué se devuelve (para personas y para el comando RefundPayment)
    private final Instant createdAt;
    private final Instant updatedAt;    // la última vez que la página se movió (o la visitó el sereno)
    private final int timeouts;         // visitas del sereno sin respuesta

    private Refund(UUID orderId, UUID paymentId, RefundStatus status, String reason, Instant createdAt,
                   Instant updatedAt, int timeouts) {
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        if (timeouts < 0) {
            throw new IllegalArgumentException("timeouts must not be negative");
        }
        this.timeouts = timeouts;
    }

    /** Abre la página: "pedí devolver este cobro". Nace PENDING y sin visitas. */
    public static Refund open(UUID orderId, UUID paymentId, String reason, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        Instant now = clock.instant();
        return new Refund(orderId, paymentId, RefundStatus.PENDING, reason, now, now, 0);
    }

    /** Reconstruye una página guardada (desde la base de datos). No aplica reglas. */
    public static Refund restore(UUID orderId, UUID paymentId, RefundStatus status, String reason, Instant createdAt,
                                 Instant updatedAt, int timeouts) {
        return new Refund(orderId, paymentId, status, reason, createdAt, updatedAt, timeouts);
    }

    /**
     * Pagos confirmó la devolución (PaymentRefunded). Las tres respuestas de siempre:
     * esperada -> DONE; repetida -> la MISMA página (nada que hacer); contradictoria (otro cobro) -> excepción.
     */
    public Refund markDone(UUID refundedPaymentId, Clock clock) {
        Objects.requireNonNull(refundedPaymentId, "refundedPaymentId must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        if (!paymentId.equals(refundedPaymentId)) {
            throw new IllegalRefundStateException(orderId, "Pagos refunded payment " + refundedPaymentId
                    + " but we asked to refund payment " + paymentId);
        }
        return switch (status) {
            case PENDING -> new Refund(orderId, paymentId, RefundStatus.DONE, reason, createdAt, clock.instant(), 0);
            case DONE -> this;   // repetida: Pagos repite su respuesta (p. ej. contestó a un reenvío del sereno)
        };
    }

    /**
     * El SERENO encontró la página parada. Una compensación NUNCA se abandona: se queda PENDING, apunta la visita
     * (+1) y la hora (así no vuelve hasta dentro de un timeout). Quien la usa reenvía RefundPayment
     * (Pagos es idempotente: devolver dos veces no devuelve el doble).
     */
    public Refund onTimeout(Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        return switch (status) {
            case PENDING -> new Refund(orderId, paymentId, status, reason, createdAt, clock.instant(), timeouts + 1);
            case DONE -> this;   // terminada mientras el sereno caminaba: nada que hacer
        };
    }

    /** ¿Está PENDING y sin moverse desde antes de {@code cutoff}? (lo que busca el sereno) */
    public boolean isStuck(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff must not be null");
        return status == RefundStatus.PENDING && updatedAt.isBefore(cutoff);
    }

    /** El reembolso no se confirma por más que se repita: algo está roto de verdad, que lo mire una persona. */
    public boolean needsHumanAttention() {
        return status == RefundStatus.PENDING && timeouts >= ALARM_AFTER;
    }

    public boolean isDone() {
        return status == RefundStatus.DONE;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public int getTimeouts() {
        return timeouts;
    }
}
