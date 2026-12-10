package com.acme.ecommerce.order.infrastructure.messaging.inbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.UUID;

/** Patrón Inbox: registra los eventos procesados para descartar duplicados. */
@ApplicationScoped
public class ProcessedEventRepository implements PanacheRepositoryBase<ProcessedEventEntity, UUID> {

    public boolean alreadyProcessed(UUID eventId) {
        return count("eventId", eventId) > 0;
    }

    /** Registra el evento como procesado. La clave primaria impide registros duplicados. */
    public void markProcessed(UUID eventId, String eventType, Instant processedAt) {
        persist(new ProcessedEventEntity(eventId, eventType, processedAt));
    }
}
