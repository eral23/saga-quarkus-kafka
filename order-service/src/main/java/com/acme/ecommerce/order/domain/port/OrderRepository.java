package com.acme.ecommerce.order.domain.port;

import com.acme.ecommerce.order.domain.model.Order;

import java.util.Optional;
import java.util.UUID;

/** Puerto de salida para la persistencia de los pedidos. */
public interface OrderRepository {

    Order save(Order order);

    /** Guarda un pedido nuevo con su clave de idempotencia, que puede ser nula. */
    Order save(Order order, UUID idempotencyKey);

    /** Busca un pedido del cliente por su clave de idempotencia. */
    Optional<Order> findByIdempotencyKey(UUID customerId, UUID idempotencyKey);

    Optional<Order> findById(UUID orderId);

    /** Pedidos de un cliente, del más reciente al más antiguo. */
    PageResult<Order> findByCustomer(UUID customerId, PageRequest pageRequest);
}
