package com.acme.ecommerce.payment.infrastructure.persistence.panache;

import com.acme.ecommerce.payment.domain.model.DeclineReason;
import com.acme.ecommerce.payment.domain.model.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class PaymentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    /** Solo en cobros FAILED. */
    @Enumerated(EnumType.STRING)
    @Column(name = "decline_reason", updatable = false, length = 50)
    private DeclineReason declineReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Solo en cobros REFUNDED. */
    @Column(name = "refunded_at")
    private Instant refundedAt;

    /** Solo para JPA. */
    protected PaymentEntity() {
    }

    public PaymentEntity(UUID id, UUID orderId, UUID customerId, BigDecimal amount, String currency,
                         PaymentStatus status, DeclineReason declineReason, Instant createdAt, Instant refundedAt) {
        this.id = id;
        this.orderId = orderId;
        this.customerId = customerId;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.declineReason = declineReason;
        this.createdAt = createdAt;
        this.refundedAt = refundedAt;
    }

    /** Actualiza el estado del cobro; el resto de los campos es inmutable. */
    public void changeStatus(PaymentStatus status, Instant refundedAt) {
        this.status = status;
        this.refundedAt = refundedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public DeclineReason getDeclineReason() {
        return declineReason;
    }

    public Instant getRefundedAt() {
        return refundedAt;
    }
}
