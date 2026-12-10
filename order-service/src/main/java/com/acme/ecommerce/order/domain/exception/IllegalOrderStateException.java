package com.acme.ecommerce.order.domain.exception;

import com.acme.ecommerce.order.domain.model.OrderStatus;

import java.util.UUID;

/** Transición no permitida por el ciclo de vida del pedido. Es un fallo permanente: no se reintenta. */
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
