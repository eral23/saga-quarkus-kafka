package com.acme.ecommerce.inventory.domain.port;

import com.acme.ecommerce.inventory.domain.model.Reservation;

/**
 * Puerto de salida (Hexagonal): "responde al orquestador".
 * El dominio y el caso de uso no saben si detrás hay un Outbox, Kafka o una paloma mensajera.
 */
public interface InventoryEventPublisher {

    /** Todo el stock del pedido quedó apartado. */
    void publishStockReserved(Reservation reservation);

    /** No se apartó nada (todo o nada). */
    void publishStockRejected(Reservation reservation);

    /** La reserva se liberó (o no había nada que liberar). Fin de la compensación. */
    void publishStockReleased(Reservation reservation);
}
