package com.acme.ecommerce.order.infrastructure.messaging;

/**
 * Nombres de los tipos de evento, tal como se guardan en outbox_events.event_type (los que publicamos)
 * y en processed_events.event_type (los que consumimos).
 * Un solo sitio para no escribir "OrderCreated" a mano en varias clases.
 */
public final class EventTypes {

    // Publicados por Order Service (Outbox)
    public static final String ORDER_CREATED = "OrderCreated";

    // Consumidos de Pagos (Inbox), Módulo 4
    public static final String PAYMENT_COMPLETED = "PaymentCompleted";
    public static final String PAYMENT_FAILED = "PaymentFailed";
    public static final String PAYMENT_REFUNDED = "PaymentRefunded";   // bloque 7d

    // Consumidos de Inventario (Inbox), bloque 6e: las respuestas a los comandos del orquestador
    public static final String STOCK_RESERVED = "StockReserved";
    public static final String STOCK_REJECTED = "StockRejected";
    public static final String STOCK_RELEASED = "StockReleased";

    private EventTypes() {
    }
}
