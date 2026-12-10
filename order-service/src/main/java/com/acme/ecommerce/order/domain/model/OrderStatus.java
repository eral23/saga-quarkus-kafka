package com.acme.ecommerce.order.domain.model;

/** Estados del pedido en el dominio, independientes del contrato OpenAPI y de los esquemas Avro. */
public enum OrderStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED
}
