package com.acme.ecommerce.inventory.domain.port;

import com.acme.ecommerce.inventory.domain.model.Reservation;

import java.util.Optional;
import java.util.UUID;

/** Puerto de salida para la persistencia de las reservas. */
public interface ReservationRepository {

    Optional<Reservation> findByOrderId(UUID orderId);

    /** Crea o actualiza la reserva. */
    void save(Reservation reservation);
}
