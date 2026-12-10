package com.acme.ecommerce.payment.infrastructure.messaging;

/** Tipos de comando almacenados en processed_commands.command_type. */
public final class CommandTypes {

    public static final String CHARGE_PAYMENT = "ChargePayment";
    public static final String REFUND_PAYMENT = "RefundPayment";

    private CommandTypes() {
    }
}
