package com.acme.ecommerce.notification.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Registro de una notificación enviada. */
public record SentNotification(UUID eventId, UUID orderId, UUID paymentId, String recipient,
                               String subject, Instant sentAt) {

    public SentNotification {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(paymentId, "paymentId must not be null");
        Objects.requireNonNull(recipient, "recipient must not be null");
        Objects.requireNonNull(subject, "subject must not be null");
        Objects.requireNonNull(sentAt, "sentAt must not be null");
    }
}
