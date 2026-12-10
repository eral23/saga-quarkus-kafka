package com.acme.ecommerce.inventory.domain.exception;

/**
 * La petición de reserva es IMPOSIBLE (sin líneas, cantidad 0 o negativa, producto en blanco...).
 * Es un fallo PERMANENTE: reintentar no sirve, el mensaje está roto -> irá a la DLQ.
 * OJO: "no hay stock" NO es esto. Eso es un "no" del negocio (Reservation REJECTED + StockRejected).
 */
public class InvalidReservationException extends RuntimeException {

    public InvalidReservationException(String message) {
        super(message);
    }
}
