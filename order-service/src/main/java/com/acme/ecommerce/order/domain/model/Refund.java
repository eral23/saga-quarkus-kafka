package com.acme.ecommerce.order.domain.model;

import com.acme.ecommerce.order.domain.exception.IllegalRefundStateException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Reembolso de un cobro recibido fuera de plazo. Inmutable.
 * <pre>
 * PENDING --PaymentRefunded--> DONE
 * </pre>
 * Mientras está pendiente, la solicitud se reenvía de forma periódica. A partir de {@value #ALARM_AFTER} intentos
 * sin respuesta se emite una alerta.
 */
public final class Refund {

    /** Intentos sin respuesta a partir de los cuales se emite una alerta. */
    public static final int ALARM_AFTER = 3;

    private final UUID orderId;
    private final UUID paymentId;
    private final RefundStatus status;
    private final String reason;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final int timeouts;         // reenvíos sin respuesta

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

    /** Crea un reembolso pendiente. */
    public static Refund open(UUID orderId, UUID paymentId, String reason, Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        Instant now = clock.instant();
        return new Refund(orderId, paymentId, RefundStatus.PENDING, reason, now, now, 0);
    }

    /** Reconstruye un reembolso persistido. */
    public static Refund restore(UUID orderId, UUID paymentId, RefundStatus status, String reason, Instant createdAt,
                                 Instant updatedAt, int timeouts) {
        return new Refund(orderId, paymentId, status, reason, createdAt, updatedAt, timeouts);
    }

    /** Marca el reembolso como completado. Es idempotente y falla si el cobro no coincide. */
    public Refund markDone(UUID refundedPaymentId, Clock clock) {
        Objects.requireNonNull(refundedPaymentId, "refundedPaymentId must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        if (!paymentId.equals(refundedPaymentId)) {
            throw new IllegalRefundStateException(orderId, "Pagos refunded payment " + refundedPaymentId
                    + " but we asked to refund payment " + paymentId);
        }
        return switch (status) {
            case PENDING -> new Refund(orderId, paymentId, RefundStatus.DONE, reason, createdAt, clock.instant(), 0);
            case DONE -> this;
        };
    }

    /** Registra un nuevo intento y mantiene el reembolso pendiente. */
    public Refund onTimeout(Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        return switch (status) {
            case PENDING -> new Refund(orderId, paymentId, status, reason, createdAt, clock.instant(), timeouts + 1);
            case DONE -> this;
        };
    }

    /** Indica si el reembolso sigue pendiente y sin cambios desde antes de {@code cutoff}. */
    public boolean isStuck(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff must not be null");
        return status == RefundStatus.PENDING && updatedAt.isBefore(cutoff);
    }

    /** Indica si el reembolso requiere intervención manual. */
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
