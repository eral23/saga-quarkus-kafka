package com.acme.ecommerce.order.infrastructure.persistence.panache;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderLine;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;

/** Convierte entre el dominio ({@link Order}) y las entidades JPA ({@link OrderEntity}). */
@ApplicationScoped
public class OrderEntityMapper {

    /** Del dominio a la entidad. */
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

    /** De la entidad al dominio. */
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
