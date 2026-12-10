package com.acme.ecommerce.payment.infrastructure.messaging;

/**
 * Nombres de los tipos de evento, tal como se guardan en outbox_events.event_type.
 * Un solo sitio para no escribir "PaymentCompleted" a mano en varias clases.
 */
public final class EventTypes {

    public static final String PAYMENT_COMPLETED = "PaymentCompleted";
    public static final String PAYMENT_FAILED = "PaymentFailed";
    public static final String PAYMENT_REFUNDED = "PaymentRefunded";

    private EventTypes() {
    }
}
