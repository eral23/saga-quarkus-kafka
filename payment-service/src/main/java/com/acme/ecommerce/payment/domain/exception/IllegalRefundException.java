package com.acme.ecommerce.payment.domain.exception;

/**
 * Un reembolso IMPOSIBLE (bloque 7d): devolver un cobro que nunca se hizo (FAILED), que no existe,
 * o con un paymentId que no es el de ese pedido. Nadie debería pedirlo: es una CONTRADICCIÓN.
 * Fallo PERMANENTE: reintentar no sirve de nada -> no se reintenta -> DLQ, para que lo mire una persona.
 */
public class IllegalRefundException extends RuntimeException {

    public
    IllegalRefundException(String message) {
        super(message);
    }
}
