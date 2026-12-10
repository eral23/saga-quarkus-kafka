package com.acme.ecommerce.order.infrastructure.messaging.kafka;

/**
 * Llegó a inventory-events un mensaje que NO es una respuesta de Inventario (p. ej. alguien publicó
 * un comando en el topic equivocado). Fallo PERMANENTE: reintentar no lo convierte en otra cosa -> DLQ.
 */
public class UnsupportedMessageException extends RuntimeException {

    public UnsupportedMessageException(String message) {
        super(message);
    }
}
