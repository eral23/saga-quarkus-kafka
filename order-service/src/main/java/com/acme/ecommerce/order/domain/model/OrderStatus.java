package com.acme.ecommerce.order.domain.model;

/**
 * Estados del pedido dentro de la saga. Es el enum del DOMINIO:
 * no depende del contrato OpenAPI ni del esquema Avro.
 */
public enum OrderStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED
}
