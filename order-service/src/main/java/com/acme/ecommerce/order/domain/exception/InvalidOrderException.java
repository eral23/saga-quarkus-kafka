package com.acme.ecommerce.order.domain.exception;

/**
 * Violación de una invariante de negocio del pedido (se traduce a HTTP 422).
 */
public class InvalidOrderException extends DomainException {

    public InvalidOrderException(String message) {
        super(message);
    }

    public InvalidOrderException(String message, Throwable cause) {
        super(message, cause);
    }
}
