package com.acme.ecommerce.payment.domain.exception;

/**
 * Los datos para cobrar son imposibles (importe no positivo, moneda inexistente...).
 * Es un fallo PERMANENTE: reintentar no sirve de nada, porque fallaría igual siempre.
 */
public class InvalidPaymentException extends RuntimeException {

    public InvalidPaymentException(String message) {
        super(message);
    }
}
