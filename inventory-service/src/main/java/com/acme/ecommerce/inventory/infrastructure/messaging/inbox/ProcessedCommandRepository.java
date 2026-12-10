package com.acme.ecommerce.inventory.infrastructure.messaging.inbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.UUID;

/** Patrón Inbox: registra los comandos procesados para descartar duplicados. */
@ApplicationScoped
public class ProcessedCommandRepository implements PanacheRepositoryBase<ProcessedCommandEntity, UUID> {

    public boolean alreadyProcessed(UUID commandId) {
        return count("commandId", commandId) > 0;
    }

    /** Registra el comando como procesado. La clave primaria impide registros duplicados. */
    public void markProcessed(UUID commandId, String commandType, Instant processedAt) {
        persist(new ProcessedCommandEntity(commandId, commandType, processedAt));
    }
}
