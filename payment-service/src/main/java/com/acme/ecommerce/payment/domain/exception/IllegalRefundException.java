package com.acme.ecommerce.payment.domain.exception;

/**
 * Reembolso no válido: cobro inexistente, rechazado o con otro {@code paymentId}.
 * Es un fallo permanente: se envía a la DLQ.
 */
public class IllegalRefundException extends RuntimeException {

    public
    IllegalRefundException(String message) {
        super(message);
    }
}
