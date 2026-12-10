package com.acme.ecommerce.payment.infrastructure.messaging;

/** Nombres de los tipos de comando, tal como se apuntan en processed_commands.command_type. */
public final class CommandTypes {

    public static final String CHARGE_PAYMENT = "ChargePayment";
    public static final String REFUND_PAYMENT = "RefundPayment";

    private CommandTypes() {
    }
}
