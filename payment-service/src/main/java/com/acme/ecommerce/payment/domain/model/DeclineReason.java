package com.acme.ecommerce.payment.domain.model;

/**
 * Por qué el negocio dijo "NO" a un cobro (un pago FAILED).
 * Es del DOMINIO: no es la clase generada por Avro (PaymentFailureReason), que es el CONTRATO.
 * Un mapper traduce una a la otra, igual que los dos OrderStatus del Módulo 1.
 */
public enum DeclineReason {
    /** El importe supera el máximo permitido por cobro. */
    AMOUNT_LIMIT_EXCEEDED
}
