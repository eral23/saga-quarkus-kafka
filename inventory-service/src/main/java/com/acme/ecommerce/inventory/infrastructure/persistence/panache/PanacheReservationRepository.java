package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import com.acme.ecommerce.inventory.domain.model.Reservation;
import com.acme.ecommerce.inventory.domain.model.ReservationLine;
import com.acme.ecommerce.inventory.domain.port.ReservationRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Adaptador de salida (Hexagonal): implementa el puerto ReservationRepository con Panache. */
@ApplicationScoped
public class PanacheReservationRepository implements ReservationRepository {

    private final ReservationEntityRepository entities;

    public PanacheReservationRepository(ReservationEntityRepository entities) {
        this.entities = entities;
    }

    @Override
    public Optional<Reservation> findByOrderId(UUID orderId) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return entities.find("orderId", orderId).firstResultOptional().map(PanacheReservationRepository::toDomain);
    }

    @Override
    public void save(Reservation reservation) {
        Objects.requireNonNull(reservation, "reservation must not be null");
        entities.findByIdOptional(reservation.getId()).ifPresentOrElse(
                existing -> existing.updateStatus(reservation.getStatus(), reservation.getUpdatedAt()),
                () -> entities.persist(toEntity(reservation)));
    }

    private static ReservationEntity toEntity(Reservation reservation) {
        return new ReservationEntity(
                reservation.getId(),
                reservation.getOrderId(),
                reservation.getStatus(),
                reservation.getRejectionReason().orElse(null),
                reservation.getRejectionDetail().orElse(null),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt(),
                reservation.getLines().stream()
                        .map(line -> new ReservationLineEmbeddable(line.productId(), line.quantity()))
                        .toList());
    }

    private static Reservation toDomain(ReservationEntity entity) {
        return Reservation.restore(
                entity.getId(),
                entity.getOrderId(),
                entity.getStatus(),
                entity.getLines().stream()
                        .map(line -> new ReservationLine(line.getProductId(), line.getQuantity()))
                        .toList(),
                entity.getRejectionReason(),
                entity.getRejectionDetail(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
