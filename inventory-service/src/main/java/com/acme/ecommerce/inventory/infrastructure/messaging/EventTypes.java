package com.acme.ecommerce.inventory.infrastructure.messaging;

/** Tipos de evento almacenados en outbox_events.event_type. */
public final class EventTypes {

    public static final String STOCK_RESERVED = "StockReserved";
    public static final String STOCK_REJECTED = "StockRejected";
    public static final String STOCK_RELEASED = "StockReleased";

    private EventTypes() {
    }
}
