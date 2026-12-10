package com.acme.ecommerce.notification.domain.port;

import com.acme.ecommerce.notification.domain.model.SentNotification;

import java.util.UUID;

/** Puerto de salida para la persistencia de las notificaciones enviadas. */
public interface SentNotificationRepository {

    /** Indica si ya se notificó el reembolso de este cobro. */
    boolean alreadySentFor(UUID paymentId);

    void record(SentNotification notification);
}
