package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.application.InventoryService;
import com.acme.ecommerce.inventory.application.ReserveStockCommand;
import com.acme.ecommerce.inventory.commands.ReleaseStock;
import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.inventory.domain.model.ReservationLine;
import com.acme.ecommerce.inventory.infrastructure.messaging.CommandTypes;
import com.acme.ecommerce.inventory.infrastructure.messaging.inbox.ProcessedCommandRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.util.UUID;

/**
 * Procesa un comando en una única transacción: Inbox, stock, reserva y Outbox.
 * Es independiente del consumidor para que cada reintento abra una transacción nueva.
 */
@ApplicationScoped
public class InventoryCommandsHandler {

    private static final Logger LOG = Logger.getLogger(InventoryCommandsHandler.class);

    private final InventoryService inventory;
    private final ProcessedCommandRepository inbox;
    private final Clock clock;

    public InventoryCommandsHandler(InventoryService inventory, ProcessedCommandRepository inbox, Clock clock) {
        this.inventory = inventory;
        this.inbox = inbox;
        this.clock = clock;
    }

    @Transactional
    public void handle(ReserveStock command) {
        if (isDuplicate(command.getCommandId(), CommandTypes.RESERVE_STOCK, command.getOrderId())) {
            return;
        }
        inventory.reserveStock(new ReserveStockCommand(
                command.getOrderId(),
                command.getLines().stream()
                        .map(line -> new ReservationLine(line.getProductId(), line.getQuantity()))
                        .toList()));
        inbox.markProcessed(command.getCommandId(), CommandTypes.RESERVE_STOCK, clock.instant());
    }

    @Transactional
    public void handle(ReleaseStock command) {
        if (isDuplicate(command.getCommandId(), CommandTypes.RELEASE_STOCK, command.getOrderId())) {
            return;
        }
        inventory.releaseStock(command.getOrderId());
        inbox.markProcessed(command.getCommandId(), CommandTypes.RELEASE_STOCK, clock.instant());
    }

    /** Comprueba en el Inbox si el comando ya fue procesado. */
    private boolean isDuplicate(UUID commandId, String commandType, UUID orderId) {
        if (inbox.alreadyProcessed(commandId)) {
            LOG.infof("Duplicate %s ignored commandId=%s orderId=%s", commandType, commandId, orderId);
            return true;
        }
        return false;
    }
}
