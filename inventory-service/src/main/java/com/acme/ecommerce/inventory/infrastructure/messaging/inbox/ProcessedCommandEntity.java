package com.acme.ecommerce.inventory.infrastructure.messaging.inbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Una línea de la "libreta" del Inbox: "este commandId ya lo cumplí". */
@Entity
@Table(name = "processed_commands")
public class ProcessedCommandEntity {

    @Id
    @Column(name = "command_id", nullable = false, updatable = false)
    private UUID commandId;

    @Column(name = "command_type", nullable = false, updatable = false, length = 100)
    private String commandType;

    @Column(name = "processed_at", nullable = false, updatable = false)
    private Instant processedAt;

    /** Solo para JPA. */
    protected ProcessedCommandEntity() {
    }

    public ProcessedCommandEntity(UUID commandId, String commandType, Instant processedAt) {
        this.commandId = commandId;
        this.commandType = commandType;
        this.processedAt = processedAt;
    }

    public UUID getCommandId() {
        return commandId;
    }
}
