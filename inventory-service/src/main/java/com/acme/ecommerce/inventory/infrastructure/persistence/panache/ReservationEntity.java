package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import com.acme.ecommerce.inventory.domain.model.RejectionReason;
import com.acme.ecommerce.inventory.domain.model.ReservationStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "stock_reservations")
public class ReservationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** UNIQUE en la base de datos (uk_stock_reservations_order): una reserva por pedido, como mucho. */
    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReservationStatus status;

    /** Solo en las REJECTED (la base de datos lo vigila con ck_stock_reservations_rejection). */
    @Enumerated(EnumType.STRING)
    @Column(name = "rejection_reason", updatable = false, length = 50)
    private RejectionReason rejectionReason;

    @Column(name = "rejection_detail", updatable = false, length = 500)
    private String rejectionDetail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Las líneas viven en su propia tabla, pero no son entidades: @ElementCollection.
     * Son el "ticket del guardarropa": lo que hay que devolver al estante si llega ReleaseStock.
     */
    @ElementCollection
    @CollectionTable(name = "stock_reservation_lines", joinColumns = @JoinColumn(name = "reservation_id"))
    @OrderBy("productId")
    private List<ReservationLineEmbeddable> lines = new ArrayList<>();

    /** Solo para JPA. */
    protected ReservationEntity() {
    }

    public ReservationEntity(UUID id, UUID orderId, ReservationStatus status, RejectionReason rejectionReason,
                             String rejectionDetail, Instant createdAt, Instant updatedAt,
                             List<ReservationLineEmbeddable> lines) {
        this.id = id;
        this.orderId = orderId;
        this.status = status;
        this.rejectionReason = rejectionReason;
        this.rejectionDetail = rejectionDetail;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.lines.addAll(lines);
    }

    /** Dirty checking: el UPDATE se hace en el COMMIT. Las líneas no cambian nunca. */
    public void updateStatus(ReservationStatus status, Instant updatedAt) {
        this.status = status;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public RejectionReason getRejectionReason() {
        return rejectionReason;
    }

    public String getRejectionDetail() {
        return rejectionDetail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<ReservationLineEmbeddable> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
