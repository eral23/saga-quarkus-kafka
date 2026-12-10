package com.acme.ecommerce.order.infrastructure.messaging;

/**
 * Nombres de los tipos de COMANDO que envía el orquestador, tal como se guardan en outbox_events.event_type.
 * (Los eventos están en EventTypes. Comando = una orden con un destinatario; evento = un hecho.)
 */
public final class CommandTypes {

    // A Inventario (topic inventory-commands)
    public static final String RESERVE_STOCK = "ReserveStock";
    public static final String RELEASE_STOCK = "ReleaseStock";

    // A Pagos (topic payment-commands)
    public static final String CHARGE_PAYMENT = "ChargePayment";
    public static final String REFUND_PAYMENT = "RefundPayment";   // bloque 7d

    private CommandTypes() {
    }
}
