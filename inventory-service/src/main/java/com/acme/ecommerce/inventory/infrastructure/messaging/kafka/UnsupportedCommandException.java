package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

/**
 * Llegó a inventory-commands un mensaje que NO es un comando de Inventario (p. ej. alguien publicó un evento
 * en el topic equivocado). Fallo PERMANENTE: reintentar no lo convierte en un comando -> DLQ.
 */
public class UnsupportedCommandException extends RuntimeException {

    public UnsupportedCommandException(String message) {
        super(message);
    }
}
