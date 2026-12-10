package com.acme.ecommerce.order.infrastructure.rest;

import com.acme.ecommerce.order.application.CreateOrderCommand;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.OrderLine;
import com.acme.ecommerce.order.domain.port.PageResult;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.CreateOrderRequest;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.OrderItemResponse;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.OrderPage;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.OrderResponse;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.OrderStatus;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Anti-Corruption Layer entre los DTOs generados (contrato) y el dominio.
 * Es el ÚNICO lugar que conoce ambos mundos.
 */
@ApplicationScoped
public class OrderRestMapper {

    public CreateOrderCommand toCommand(CreateOrderRequest request,UUID customerId) {
        return new CreateOrderCommand(
                customerId,
                request.getCurrency(),
                request.getItems().stream()
                        .map(item -> new CreateOrderCommand.Line(
                                item.getProductId(), item.getQuantity(), item.getUnitPrice()))
                        .toList());
    }

    public OrderResponse toResponse(Order order) {
        return new OrderResponse()
                .id(order.getId())
                .customerId(order.getCustomerId())
                .status(toApiStatus(order.getStatus()))
                .currency(order.getCurrency().getCurrencyCode())
                .items(order.getLines().stream().map(this::toItemResponse).toList())
                .totalAmount(order.getTotalAmount())
                .createdAt(order.getCreatedAt().atOffset(ZoneOffset.UTC))
                .updatedAt(order.getUpdatedAt().atOffset(ZoneOffset.UTC));
    }

    public OrderPage toPage(PageResult<Order> result) {
        return new OrderPage()
                .items(result.content().stream().map(this::toResponse).toList())
                .page(result.page())
                .size(result.size())
                .totalElements(result.totalElements())
                .totalPages(result.totalPages());
    }

    private OrderItemResponse toItemResponse(OrderLine line) {
        return new OrderItemResponse()
                .productId(line.productId())
                .quantity(line.quantity())
                .unitPrice(line.unitPrice())
                .lineTotal(line.lineTotal());
    }

    /**
     * Switch exhaustivo: si mañana el dominio añade un estado, esto deja de compilar
     * y nos obliga a decidir conscientemente cómo exponerlo en el contrato.
     */
    private OrderStatus toApiStatus(com.acme.ecommerce.order.domain.model.OrderStatus status) {
        return switch (status) {
            case PENDING -> OrderStatus.PENDING;
            case APPROVED -> OrderStatus.APPROVED;
            case REJECTED -> OrderStatus.REJECTED;
            case CANCELLED -> OrderStatus.CANCELLED;
        };
    }
}
