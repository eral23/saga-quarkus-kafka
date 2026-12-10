package com.acme.ecommerce.payment.domain.model;

/** Motivos de rechazo de un cobro en el dominio, independientes del contrato Avro. */
public enum DeclineReason {
    /** El importe supera el máximo permitido por cobro. */
    AMOUNT_LIMIT_EXCEEDED
}
