package com.acme.ecommerce.order.infrastructure.messaging.kafka;

/** Mensaje de un tipo no soportado por el consumidor. Es un fallo permanente: se envía a la DLQ. */
public class UnsupportedMessageException extends RuntimeException {

    public UnsupportedMessageException(String message) {
        super(message);
    }
}
