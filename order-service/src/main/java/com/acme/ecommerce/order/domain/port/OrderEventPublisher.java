package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Order;

/**
 * Puerto de salida (Hexagonal) para ANUNCIAR hechos del pedido a otros servicios.
 * El dominio dice QUÉ se anuncia; la infraestructura decide CÓMO (hoy: Kafka + Avro).
 */
public interface OrderEventPublisher {

    /** Anuncia que se ha creado un pedido (evento OrderCreated). */
    void publishOrderCreated(Order order);
}
