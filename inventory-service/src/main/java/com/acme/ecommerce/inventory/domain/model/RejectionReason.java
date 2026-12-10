package com.acme.ecommerce.inventory.domain.model;

/** Motivos de rechazo de una reserva en el dominio, independientes del contrato Avro. */
public enum RejectionReason {

    /** Stock insuficiente. */
    OUT_OF_STOCK,

    /** Producto inexistente. */
    UNKNOWN_PRODUCT
}
