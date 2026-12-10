package com.acme.ecommerce.inventory.infrastructure.messaging;

/**
 * Nombres de los tipos de evento, tal como se guardan en outbox_events.event_type.
 * Un solo sitio para no escribir "StockReserved" a mano en varias clases.
 */
public final class EventTypes {

    public static final String STOCK_RESERVED = "StockReserved";
    public static final String STOCK_REJECTED = "StockRejected";
    public static final String STOCK_RELEASED = "StockReleased";

    private EventTypes() {
    }
}
