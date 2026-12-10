package com.acme.ecommerce.payment.domain.model;

public enum PaymentStatus {
    /** Cobro realizado. */
    COMPLETED,
    /** Cobro rechazado por una regla de negocio. */
    FAILED,
    /** Cobro reembolsado. */
    REFUNDED
}
