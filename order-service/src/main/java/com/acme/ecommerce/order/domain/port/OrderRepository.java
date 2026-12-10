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

    /** Guarda un pedido NUEVO con su "número de cheque" (puede ser null: entonces no hay protección de doble clic). */
    Order save(Order order, UUID idempotencyKey);

    /** ¿Este cliente ya tiene un pedido con este "número de cheque"? (Con null, nunca lo hay.) */
    Optional<Order> findByIdempotencyKey(UUID customerId, UUID idempotencyKey);

    Optional<Order> findById(UUID orderId);

    /** Los pedidos de UN cliente, del más reciente al más antiguo. */
    PageResult<Order> findByCustomer(UUID customerId, PageRequest pageRequest);
}
