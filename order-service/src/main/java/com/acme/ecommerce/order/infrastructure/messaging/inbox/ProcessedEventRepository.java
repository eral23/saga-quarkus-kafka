package com.acme.ecommerce.order.infrastructure.messaging.inbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.UUID;

/** Patrón Inbox: recuerda qué eventos ya se procesaron, para ignorar los duplicados. */
@ApplicationScoped
public class ProcessedEventRepository implements PanacheRepositoryBase<ProcessedEventEntity, UUID> {

    public boolean alreadyProcessed(UUID eventId) {
        return count("eventId", eventId) > 0;
    }

    /**
     * Apunta el evento como procesado. La PRIMARY KEY (event_id) es la última red de seguridad:
     * si dos copias intentaran apuntarse a la vez, la segunda fallaría y haría rollback.
     */
    public void markProcessed(UUID eventId, String eventType, Instant processedAt) {
        persist(new ProcessedEventEntity(eventId, eventType, processedAt));
    }
}
