package com.acme.ecommerce.order.domain.exception;

import java.util.UUID;

public class OrderNotFoundException extends DomainException {

    private final UUID orderId;

    public OrderNotFoundException(UUID orderId) {
        super("Order " + orderId + " was not found");
        this.orderId = orderId;
    }

    public UUID getOrderId() {
        return orderId;
    }
}
