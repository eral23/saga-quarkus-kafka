package com.acme.ecommerce.inventory.domain.port;

import com.acme.ecommerce.inventory.domain.model.Reservation;

/** Puerto de salida para responder al orquestador. */
public interface InventoryEventPublisher {

    /** Publica una reserva realizada. */
    void publishStockReserved(Reservation reservation);

    /** Publica una reserva rechazada. */
    void publishStockRejected(Reservation reservation);

    /** Publica una liberación de stock. */
    void publishStockReleased(Reservation reservation);
}
