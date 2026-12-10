package com.acme.ecommerce.inventory.infrastructure.messaging;

import com.acme.ecommerce.inventory.domain.model.RejectionReason;
import com.acme.ecommerce.inventory.domain.model.Reservation;
import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockRejectionReason;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Objects;
import java.util.UUID;

/** Convierte las reservas del dominio en eventos Avro. */
@ApplicationScoped
public class InventoryEventMapper {

    /** occurredAt corresponde a la fecha de la reserva. */
    public StockReserved toStockReserved(Reservation reservation, UUID eventId) {
        Objects.requireNonNull(reservation, "reservation must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        return StockReserved.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(reservation.getCreatedAt())
                .setOrderId(reservation.getOrderId())
                .build();
    }

    public StockRejected toStockRejected(Reservation reservation, UUID eventId) {
        Objects.requireNonNull(reservation, "reservation must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        RejectionReason reason = reservation.getRejectionReason().orElseThrow(() ->
                new IllegalStateException("Reservation " + reservation.getId() + " is not rejected"));
        return StockRejected.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(reservation.getCreatedAt())
                .setOrderId(reservation.getOrderId())
                .setReason(toContract(reason))
                .setDetail(reservation.getRejectionDetail().orElse(""))
                .build();
    }

    /** occurredAt corresponde a la fecha de la liberación. */
    public StockReleased toStockReleased(Reservation reservation, UUID eventId) {
        Objects.requireNonNull(reservation, "reservation must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        return StockReleased.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(reservation.getUpdatedAt())
                .setOrderId(reservation.getOrderId())
                .build();
    }

    /** Switch exhaustivo: un motivo nuevo obliga a definir su equivalente en el contrato. */
    static StockRejectionReason toContract(RejectionReason reason) {
        return switch (reason) {
            case OUT_OF_STOCK -> StockRejectionReason.OUT_OF_STOCK;
            case UNKNOWN_PRODUCT -> StockRejectionReason.UNKNOWN_PRODUCT;
        };
    }
}
