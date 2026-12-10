package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.RefundStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** Una fila del libro de devoluciones (V7). */
@Entity
@Table(name = "order_refunds")
public class RefundEntity {

    /** Un reembolso por pedido: la clave ES el orderId. */
    @Id
    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RefundStatus status;

    @Column(name = "reason", nullable = false, updatable = false, length = 200)
    private String reason;

    @Column(name = "timeouts", nullable = false)
    private int timeouts;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Bloqueo optimista: el PaymentRefunded (hilo del consumidor) y el sereno (hilo del scheduler)
     * podrían tocar la misma página a la vez. El segundo COMMIT falla -> nada se guarda de él -> relee después.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Solo para JPA. */
    protected RefundEntity() {
    }

    public RefundEntity(UUID orderId, UUID paymentId, RefundStatus status, String reason, int timeouts,
                        Instant createdAt, Instant updatedAt) {
        this.orderId = orderId;
        this.paymentId = paymentId;
        this.status = status;
        this.reason = reason;
        this.timeouts = timeouts;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** La ÚNICA forma de cambiar una fila. Dirty checking: el UPDATE (con la comprobación de version) va en el COMMIT. */
    public void moveTo(RefundStatus status, Instant updatedAt, int timeouts) {
        this.status = status;
        this.updatedAt = updatedAt;
        this.timeouts = timeouts;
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

    public int getTimeouts() {
        return timeouts;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
