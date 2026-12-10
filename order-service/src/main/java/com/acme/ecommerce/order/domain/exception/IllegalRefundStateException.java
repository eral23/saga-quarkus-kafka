package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/**
 * Evento incompatible con el estado del reembolso, por ejemplo un {@code paymentId} distinto del solicitado.
 * Es un fallo permanente: se envía a la DLQ.
 */
public class IllegalRefundStateException extends DomainException {

    private final UUID orderId;

    public IllegalRefundStateException(UUID orderId, String message) {
        super("Refund of order " + orderId + ": " + message);
        this.orderId = orderId;
    }

    public UUID getOrderId() {
        return orderId;
    }
}
