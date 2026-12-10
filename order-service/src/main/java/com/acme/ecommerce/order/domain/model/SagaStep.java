package com.acme.ecommerce.order.domain.model;

/** Pasos de la saga. El cobro se realiza al final por ser la operación más costosa de revertir. */
public enum SagaStep {

    /** Reserva solicitada; pendiente de StockReserved o StockRejected. */
    RESERVING_STOCK,

    /** Stock reservado y cobro solicitado; pendiente de PaymentCompleted o PaymentFailed. */
    CHARGING_PAYMENT,

    /** Compensación en curso; pendiente de StockReleased. */
    RELEASING_STOCK,

    /** Finalizada: pedido aprobado. */
    APPROVED,

    /** Finalizada: pedido rechazado. */
    REJECTED
}
