package com.acme.ecommerce.order.domain.exception;

/**
 * Raíz de las excepciones de negocio. Unchecked para no contaminar firmas,
 * pero siempre traducidas a una respuesta HTTP concreta en la capa REST.
 */
public abstract class DomainException extends RuntimeException {

    protected DomainException(String message) {
        super(message);
    }

    protected DomainException(String message, Throwable cause) {
        super(message, cause);
    }
}
