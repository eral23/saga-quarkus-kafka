package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/**
 * Llegó un PaymentRefunded para un pedido que NO tiene página en el libro de devoluciones: nunca pedimos
 * ese reembolso. Fallo PERMANENTE: reintentar no hace aparecer la página -> DLQ.
 */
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
