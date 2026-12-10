package com.acme.ecommerce.notification.infrastructure.persistence.panache;

import com.acme.ecommerce.notification.domain.model.SentNotification;
import com.acme.ecommerce.notification.domain.port.SentNotificationRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Objects;
import java.util.UUID;

/** Implementación de {@link SentNotificationRepository} con Panache. */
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

    /** Solo inserción: las restricciones de la tabla impiden notificaciones duplicadas. */
    @Override
    public void record(SentNotification notification) {
        Objects.requireNonNull(notification, "notification must not be null");
        entities.persist(new SentNotificationEntity(notification.eventId(), notification.paymentId(),
                notification.orderId(), notification.recipient(), notification.subject(), notification.sentAt()));
    }
}
