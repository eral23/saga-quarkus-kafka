package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Order;

import java.util.Optional;
import java.util.UUID;

/**
 * Puerto de salida (Hexagonal). El dominio define QUÉ necesita;
 * la infraestructura decide CÓMO (memoria hoy, Panache/PostgreSQL en el Módulo 2).
 */
public interface OrderRepository {

    Order save(Order order);

    Optional<Order> findById(UUID orderId);

    /** Pedidos ordenados del más reciente al más antiguo. */
    PageResult<Order> findAll(PageRequest pageRequest);
}
