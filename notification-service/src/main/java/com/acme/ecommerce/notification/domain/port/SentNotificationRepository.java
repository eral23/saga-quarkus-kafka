package com.acme.ecommerce.notification.domain.port;

import com.acme.ecommerce.notification.domain.model.SentNotification;

import java.util.UUID;

/** Puerto de SALIDA: la bandeja de enviados (tabla sent_notifications). */
public interface SentNotificationRepository {

    /** ¿Ya le escribimos al cliente por ESTE cobro? (la butaca: paymentId, no el eventId) */
    boolean alreadySentFor(UUID paymentId);

    void record(SentNotification notification);
}
