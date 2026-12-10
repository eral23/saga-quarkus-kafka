package com.acme.ecommerce.inventory.application;

import com.acme.ecommerce.inventory.domain.model.ReservationLine;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Entrada del caso de uso "reservar el stock de un pedido".
 * Desacopla la capa de aplicación de la clase generada por Avro (ReserveStock).
 */
public record ReserveStockCommand(UUID orderId, List<ReservationLine> lines) {

    public ReserveStockCommand {
        Objects.requireNonNull(orderId, "orderId must not be null");
        lines = List.copyOf(Objects.requireNonNull(lines, "lines must not be null"));
    }
}
