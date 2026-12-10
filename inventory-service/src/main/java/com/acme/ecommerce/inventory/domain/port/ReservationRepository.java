package com.acme.ecommerce.inventory.domain.port;

import com.acme.ecommerce.inventory.domain.model.Reservation;

import java.util.Optional;
import java.util.UUID;

/** Puerto de salida (Hexagonal): la libreta de reservas (una por pedido, como mucho). */
public interface ReservationRepository {

    Optional<Reservation> findByOrderId(UUID orderId);

    /** Crea la reserva o, si ya existe, guarda su nuevo estado. */
    void save(Reservation reservation);
}
