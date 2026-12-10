package com.acme.ecommerce.order.domain.exception;

import com.acme.ecommerce.order.domain.model.OrderStatus;

import java.util.UUID;

/**
 * Un cambio de estado que el ciclo de vida del pedido NO permite (p. ej. aprobar un pedido ya RECHAZADO).
 * <p>
 * En la saga no es un "no" normal del negocio: significa que llegó un evento IMPOSIBLE
 * (cada pedido tiene un único resultado de pago). Por eso es un fallo PERMANENTE: no se reintenta.
 */
public class IllegalOrderStateException extends DomainException {

    private final UUID orderId;
    private final OrderStatus currentStatus;
    private final OrderStatus requestedStatus;

    public IllegalOrderStateException(UUID orderId, OrderStatus currentStatus, OrderStatus requestedStatus) {
        super("Order " + orderId + " cannot go from " + currentStatus + " to " + requestedStatus);
        this.orderId = orderId;
        this.currentStatus = currentStatus;
        this.requestedStatus = requestedStatus;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public OrderStatus getCurrentStatus() {
        return currentStatus;
    }

    public OrderStatus getRequestedStatus() {
        return requestedStatus;
    }
}
