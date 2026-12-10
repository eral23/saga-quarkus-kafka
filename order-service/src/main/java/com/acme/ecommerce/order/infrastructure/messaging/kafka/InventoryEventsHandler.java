package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.order.application.OrderSagaOrchestrator;
import com.acme.ecommerce.order.infrastructure.messaging.EventTypes;
import com.acme.ecommerce.order.infrastructure.messaging.inbox.ProcessedEventRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.time.Clock;
import java.util.UUID;

/**
 * Procesa UNA respuesta de Inventario dentro de UNA transacción: Inbox + avisar al director + apuntar.
 * El sello del Inbox, el nuevo paso de la saga y el siguiente comando (Outbox) se guardan JUNTOS.
 */
@ApplicationScoped
public class InventoryEventsHandler {

    private static final Logger LOG = Logger.getLogger(InventoryEventsHandler.class);

    private final OrderSagaOrchestrator saga;
    private final ProcessedEventRepository inbox;
    private final Clock clock;

    public InventoryEventsHandler(OrderSagaOrchestrator saga, ProcessedEventRepository inbox, Clock clock) {
        this.saga = saga;
        this.inbox = inbox;
        this.clock = clock;
    }

    @Transactional
    public void handle(StockReserved event) {
        if (isDuplicate(event.getEventId(), EventTypes.STOCK_RESERVED, event.getOrderId())) {
            return;
        }
        saga.onStockReserved(event.getOrderId());
        inbox.markProcessed(event.getEventId(), EventTypes.STOCK_RESERVED, clock.instant());
    }

    @Transactional
    public void handle(StockRejected event) {
        if (isDuplicate(event.getEventId(), EventTypes.STOCK_REJECTED, event.getOrderId())) {
            return;
        }
        // reason para el código (se guarda en la saga); detail para las personas (solo al log).
        LOG.infof("Stock rejected for orderId=%s reason=%s detail=%s", event.getOrderId(), event.getReason(), event.getDetail());
        saga.onStockRejected(event.getOrderId(), event.getReason().name());
        inbox.markProcessed(event.getEventId(), EventTypes.STOCK_REJECTED, clock.instant());
    }

    @Transactional
    public void handle(StockReleased event) {
        if (isDuplicate(event.getEventId(), EventTypes.STOCK_RELEASED, event.getOrderId())) {
            return;
        }
        saga.onStockReleased(event.getOrderId());
        inbox.markProcessed(event.getEventId(), EventTypes.STOCK_RELEASED, clock.instant());
    }

    /** Primera defensa (Inbox, 🎟️): ¿ya procesé ESTE mensaje (mismo eventId)? La segunda es la saga (💺). */
    private boolean isDuplicate(UUID eventId, String eventType, UUID orderId) {
        if (inbox.alreadyProcessed(eventId)) {
            LOG.infof("Duplicate %s ignored eventId=%s orderId=%s", eventType, eventId, orderId);
            return true;
        }
        return false;
    }
}
