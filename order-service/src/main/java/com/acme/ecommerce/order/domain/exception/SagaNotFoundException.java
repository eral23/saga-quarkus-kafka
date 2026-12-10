package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

/**
 * Llegó una respuesta (de Inventario o de Pagos) para un pedido que NO tiene saga: Ana no encuentra
 * a ese cliente en su libreta. Fallo PERMANENTE: reintentar no hace aparecer la saga -> DLQ.
 */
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
