package com.acme.ecommerce.payment.infrastructure.messaging.inbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.UUID;

/**
 * Patrón Inbox: recuerda qué comandos ya se cumplieron, para ignorar los duplicados (🎟️ la entrada rota).
 * Antes (Módulo 3) apuntaba eventIds de OrderCreated; desde el bloque 6d, Pagos recibe COMANDOS y apunta commandIds.
 */
@ApplicationScoped
public class ProcessedCommandRepository implements PanacheRepositoryBase<ProcessedCommandEntity, UUID> {

    public boolean alreadyProcessed(UUID commandId) {
        return count("commandId", commandId) > 0;
    }

    /**
     * Apunta el comando como cumplido. La PRIMARY KEY (command_id) es la última red de seguridad:
     * si dos copias intentaran apuntarse a la vez, la segunda fallaría y haría rollback.
     */
    public void markProcessed(UUID commandId, String commandType, Instant processedAt) {
        persist(new ProcessedCommandEntity(commandId, commandType, processedAt));
    }
}
