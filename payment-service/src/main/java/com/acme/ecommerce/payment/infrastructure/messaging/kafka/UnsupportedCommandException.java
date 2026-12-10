package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

/** Mensaje de un tipo no soportado por el consumidor. Es un fallo permanente: se envía a la DLQ. */
public class UnsupportedCommandException extends RuntimeException {

    public UnsupportedCommandException(String message) {
        super(message);
    }
}
