package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Order;

/** Puerto de salida para publicar los eventos del pedido. */
public interface OrderEventPublisher {

    /** Publica el evento OrderCreated. */
    void publishOrderCreated(Order order);
}
