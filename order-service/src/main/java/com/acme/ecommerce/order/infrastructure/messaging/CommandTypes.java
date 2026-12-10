package com.acme.ecommerce.order.infrastructure.messaging;

/** Tipos de comando almacenados en outbox_events.event_type. */
public final class CommandTypes {

    // Topic inventory-commands
    public static final String RESERVE_STOCK = "ReserveStock";
    public static final String RELEASE_STOCK = "ReleaseStock";

    // Topic payment-commands
    public static final String CHARGE_PAYMENT = "ChargePayment";
    public static final String REFUND_PAYMENT = "RefundPayment";

    private CommandTypes() {
    }
}
