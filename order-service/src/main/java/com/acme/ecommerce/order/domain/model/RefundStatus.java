package com.acme.ecommerce.order.domain.model;

/** Estado de un reembolso desde la perspectiva de order-service. */
public enum RefundStatus {

    /** Solicitado a payment-service, pendiente de confirmación. */
    PENDING,

    /** Confirmado por payment-service. */
    DONE
}
