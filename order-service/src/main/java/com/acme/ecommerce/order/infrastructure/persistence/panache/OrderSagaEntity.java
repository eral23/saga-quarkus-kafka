package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.SagaStep;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_sagas")
public class OrderSagaEntity {

    /** Una saga por pedido: la clave ES el orderId. */
    @Id
    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "step", nullable = false, length = 30)
    private SagaStep step;

    @Column(name = "rejection_reason", length = 200)
    private String rejectionReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Bloque 7c (V6): cuántas veces el sereno encontró la página parada EN EL PASO ACTUAL. */
    @Column(name = "timeouts", nullable = false)
    private int timeouts;

    /**
     * Bloqueo optimista: las respuestas llegan por TOPICS distintos (inventory-events, payment-completed...),
     * así que dos hilos distintos podrían tocar la misma saga a la vez. El segundo COMMIT falla -> @Retry -> relee.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Solo para JPA. */
    protected OrderSagaEntity() {
    }

    public OrderSagaEntity(UUID orderId, SagaStep step, String rejectionReason, Instant createdAt, Instant updatedAt,
                           int timeouts) {
        this.orderId = orderId;
        this.step = step;
        this.rejectionReason = rejectionReason;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.timeouts = timeouts;
    }

    /** Dirty checking: el UPDATE (con la comprobación de version) se hace en el COMMIT. */
    public void moveTo(SagaStep step, String rejectionReason, Instant updatedAt, int timeouts) {
        this.step = step;
        this.rejectionReason = rejectionReason;
        this.updatedAt = updatedAt;
        this.timeouts = timeouts;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public SagaStep getStep() {
        return step;
    }

    public String getRejectionReason() {
        return rejectionReason;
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

    public long getVersion() {
        return version;
    }
}
