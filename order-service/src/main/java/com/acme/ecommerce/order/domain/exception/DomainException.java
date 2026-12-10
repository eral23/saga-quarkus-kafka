package com.acme.ecommerce.order.domain.exception;

/** Excepción base de negocio. Se traduce a una respuesta HTTP en la capa REST. */
public abstract class DomainException extends RuntimeException {

    protected DomainException(String message) {
        super(message);
    }

    protected DomainException(String message, Throwable cause) {
        super(message, cause);
    }
}
