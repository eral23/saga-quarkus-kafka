package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/** No existe una saga para el pedido indicado. Es un fallo permanente: se envía a la DLQ. */
public class SagaNotFoundException extends DomainException {

    private final UUID orderId;

    public SagaNotFoundException(UUID orderId) {
        super("Saga of order " + orderId + " was not found");
        this.orderId = orderId;
    }

    public UUID getOrderId() {
        return orderId;
    }
}
