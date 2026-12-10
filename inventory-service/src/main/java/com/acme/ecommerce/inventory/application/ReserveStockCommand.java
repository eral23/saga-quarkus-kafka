package com.acme.ecommerce.inventory.application;

import com.acme.ecommerce.inventory.domain.model.ReservationLine;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Comando de entrada del caso de uso de reserva. Desacopla la aplicación de las clases Avro. */
public record ReserveStockCommand(UUID orderId, List<ReservationLine> lines) {

    public ReserveStockCommand {
        Objects.requireNonNull(orderId, "orderId must not be null");
        lines = List.copyOf(Objects.requireNonNull(lines, "lines must not be null"));
    }
}
