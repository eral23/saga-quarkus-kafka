package com.acme.ecommerce.payment.domain.exception;

/**
 * Datos de cobro no válidos, por ejemplo un importe no positivo o una moneda inexistente.
 * Es un fallo permanente: no se reintenta.
 */
public class InvalidPaymentException extends RuntimeException {

    public InvalidPaymentException(String message) {
        super(message);
    }
}
