package com.acme.ecommerce.payment.infrastructure.messaging;

/** Tipos de evento almacenados en outbox_events.event_type. */
public final class EventTypes {

    public static final String PAYMENT_COMPLETED = "PaymentCompleted";
    public static final String PAYMENT_FAILED = "PaymentFailed";
    public static final String PAYMENT_REFUNDED = "PaymentRefunded";

    private EventTypes() {
    }
}
