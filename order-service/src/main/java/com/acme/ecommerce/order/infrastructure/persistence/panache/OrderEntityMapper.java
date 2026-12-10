package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderLine;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;

/**
 * Traductor entre el dominio ({@link Order}) y las entidades JPA ({@link OrderEntity}).
 * Es el equivalente, en el lado de la base de datos, de OrderRestMapper en el lado HTTP.
 */
@ApplicationScoped
public class OrderEntityMapper {

    /** Dominio → base de datos (para guardar). */
    public OrderEntity toEntity(Order order) {
        OrderEntity entity = new OrderEntity(
                order.getId(),
                order.getCustomerId(),
                order.getCurrency().getCurrencyCode(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCreatedAt(),
                order.getUpdatedAt());
        order.getLines().forEach(line ->
                entity.addLine(new OrderLineEntity(line.productId(), line.quantity(), line.unitPrice())));
        return entity;
    }

    /** Base de datos → dominio (para leer). Usa restore: el pedido "se despierta", no "nace". */
    public Order toDomain(OrderEntity entity) {
        List<OrderLine> lines = entity.getLines().stream()
                .map(line -> new OrderLine(line.getProductId(), line.getQuantity(), line.getUnitPrice()))
                .toList();
        return Order.restore(
                entity.getId(),
                entity.getCustomerId(),
                entity.getCurrency(),
                lines,
                entity.getTotalAmount(),
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
