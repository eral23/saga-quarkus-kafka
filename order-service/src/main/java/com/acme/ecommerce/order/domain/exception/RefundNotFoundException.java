package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/** Confirmación de un reembolso que no fue solicitado. Es un fallo permanente: se envía a la DLQ. */
public class RefundNotFoundException extends DomainException {

    private final UUID orderId;

    public RefundNotFoundException(UUID orderId) {
        super("Refund of order " + orderId + " was not found: it was never requested");
        this.orderId = orderId;
    }

    public UUID getOrderId() {
        return orderId;
    }
}
