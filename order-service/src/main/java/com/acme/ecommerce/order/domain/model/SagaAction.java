package com.acme.ecommerce.order.domain.model;

/** Acciones que el orquestador debe ejecutar tras una transición de la saga. */
public enum SagaAction {

    /** Solicitar la reserva de stock. */
    RESERVE_STOCK,

    /** Solicitar el cobro. */
    CHARGE_PAYMENT,

    /** Solicitar la liberación del stock (compensación). */
    RELEASE_STOCK,

    /** Aprobar el pedido. */
    APPROVE_ORDER,

    /** Rechazar el pedido. */
    REJECT_ORDER,

    /** Solicitar el reembolso de un cobro tardío (compensación). */
    REFUND_PAYMENT,

    /** Sin acción: evento repetido. */
    NONE
}
