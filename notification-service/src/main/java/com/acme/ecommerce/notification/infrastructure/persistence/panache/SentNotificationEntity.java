package com.acme.ecommerce.notification.infrastructure.persistence.panache;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * El "espejo" de una fila de sent_notifications. Todo es updatable=false: una línea de la bandeja de enviados
 * se escribe UNA vez y no se corrige nunca (lo enviado, enviado está).
 */
@Entity
@Table(name = "sent_notifications")
public class SentNotificationEntity {

    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "recipient", nullable = false, updatable = false, length = 320)
    private String recipient;

    @Column(name = "subject", nullable = false, updatable = false, length = 200)
    private String subject;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    /** Solo para JPA. */
    protected SentNotificationEntity() {
    }

    public SentNotificationEntity(UUID eventId, UUID paymentId, UUID orderId, String recipient, String subject,
                                  Instant sentAt) {
        this.eventId = eventId;
        this.paymentId = paymentId;
        this.orderId = orderId;
        this.recipient = recipient;
        this.subject = subject;
        this.sentAt = sentAt;
    }

    public UUID getEventId() {
        return eventId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public String getRecipient() {
        return recipient;
    }

    public String getSubject() {
        return subject;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
