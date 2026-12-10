package com.acme.ecommerce.notification.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Una línea de la BANDEJA DE ENVIADOS: "por este cobro ya le escribimos al cliente".
 * Se apunta DESPUÉS de enviar (enviar -> apuntar): si el servicio se cae entre los dos pasos,
 * el cliente recibe un correo repetido, pero nunca se queda sin correo ("mejor dos que ninguno").
 */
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
