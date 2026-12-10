package com.acme.ecommerce.order.domain.model;

/**
 * En qué punto está un reembolso, visto desde Order Service (bloque 7d): el libro de devoluciones de la tienda.
 * Solo dos palabras: "lo pedí y espero" o "Pagos confirmó". (REFUNDED es una palabra de Pagos, no de este libro.)
 */
public enum RefundStatus {

    /** Se pidió RefundPayment a Pagos; esperando PaymentRefunded. El sereno vigila estas páginas. */
    PENDING,

    /** Pagos confirmó la devolución (PaymentRefunded). Página cerrada. */
    DONE
}
