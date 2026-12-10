package com.acme.ecommerce.notification.infrastructure.persistence.panache;

import com.acme.ecommerce.notification.domain.model.SentNotification;
import com.acme.ecommerce.notification.domain.port.SentNotificationRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Objects;
import java.util.UUID;

/** Adaptador (el "recepcionista"): cumple el puerto de la bandeja de enviados con Panache. */
@ApplicationScoped
public class PanacheSentNotificationRepository implements SentNotificationRepository {

    private final SentNotificationEntityRepository entities;

    public PanacheSentNotificationRepository(SentNotificationEntityRepository entities) {
        this.entities = entities;
    }

    @Override
    public boolean alreadySentFor(UUID paymentId) {
        return entities.count("paymentId", paymentId) > 0;
    }

    /**
     * Solo INSERT: una línea de la bandeja nunca se actualiza. Las dos redes de la tabla (V1):
     * la PRIMARY KEY event_id (la entrada) y el UNIQUE payment_id (la butaca).
     */
    @Override
    public void record(SentNotification notification) {
        Objects.requireNonNull(notification, "notification must not be null");
        entities.persist(new SentNotificationEntity(notification.eventId(), notification.paymentId(),
                notification.orderId(), notification.recipient(), notification.subject(), notification.sentAt()));
    }
}
