package com.acme.ecommerce.order.infrastructure.messaging;

/** Tipos de evento publicados y consumidos por el servicio. */
public final class EventTypes {

    // Publicados
    public static final String ORDER_CREATED = "OrderCreated";

    // Consumidos de payment-service
    public static final String PAYMENT_COMPLETED = "PaymentCompleted";
    public static final String PAYMENT_FAILED = "PaymentFailed";
    public static final String PAYMENT_REFUNDED = "PaymentRefunded";

    // Consumidos de inventory-service
    public static final String STOCK_RESERVED = "StockReserved";
    public static final String STOCK_REJECTED = "StockRejected";
    public static final String STOCK_RELEASED = "StockReleased";

    private EventTypes() {
    }
}
