package com.acme.ecommerce.inventory.domain.model;

import com.acme.ecommerce.inventory.domain.exception.InvalidReservationException;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Reserva de stock de un pedido, que tiene como máximo una. Inmutable. */
public final class Reservation {

    private final UUID id;
    private final UUID orderId;
    private final ReservationStatus status;
    private final List<ReservationLine> lines;
    private final RejectionReason rejectionReason;      // solo si REJECTED
    private final String rejectionDetail;               // solo si REJECTED; informativo
    private final Instant createdAt;
    private final Instant updatedAt;

    private Reservation(UUID id, UUID orderId, ReservationStatus status, List<ReservationLine> lines,
                        RejectionReason rejectionReason, String rejectionDetail, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.orderId = orderId;
        this.status = status;
        this.lines = List.copyOf(lines);
        this.rejectionReason = rejectionReason;
        this.rejectionDetail = rejectionDetail;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /**
     * Evalúa la reserva de las líneas de un pedido: se reservan todas o ninguna. No modifica el stock.
     * <ul>
     * <li><b>Datos no válidos</b>: lanza {@code InvalidReservationException}.</li>
     * <li><b>Sin stock o producto inexistente</b>: devuelve una reserva REJECTED.</li>
     * </ul>
     * @param stockByProduct stock por producto; los productos inexistentes no aparecen en el mapa
     */
    public static Reservation attempt(UUID orderId, List<ReservationLine> requested,
                                      Map<String, StockItem> stockByProduct, Clock clock) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(requested, "requested must not be null");
        Objects.requireNonNull(stockByProduct, "stockByProduct must not be null");
        Objects.requireNonNull(clock, "clock must not be null");

        List<ReservationLine> lines = mergeSameProduct(requested, orderId);
        Instant now = clock.instant();

        // Comprueba que existan todos los productos.
        for (ReservationLine line : lines) {
            if (!stockByProduct.containsKey(line.productId())) {
                return rejected(orderId, lines, RejectionReason.UNKNOWN_PRODUCT,
                        "unknown product " + line.productId(), now);
            }
        }
        // Comprueba el stock de todas las líneas antes de reservar.
        for (ReservationLine line : lines) {
            StockItem stock = stockByProduct.get(line.productId());
            if (!stock.canSupply(line.quantity())) {
                return rejected(orderId, lines, RejectionReason.OUT_OF_STOCK,
                        line.productId() + ": requested " + line.quantity() + ", available " + stock.getAvailable(), now);
            }
        }
        return new Reservation(UUID.randomUUID(), orderId, ReservationStatus.RESERVED, lines, null, null, now, now);
    }

    /** Registra la liberación de un pedido sin reserva previa, de modo que una reserva posterior no aparte stock. */
    public static Reservation releasedWithoutReservation(UUID orderId, Clock clock) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        Instant now = clock.instant();
        return new Reservation(UUID.randomUUID(), orderId, ReservationStatus.RELEASED, List.of(), null, null, now, now);
    }

    /** Reconstruye una reserva persistida. */
    public static Reservation restore(UUID id, UUID orderId, ReservationStatus status, List<ReservationLine> lines,
                                      RejectionReason rejectionReason, String rejectionDetail,
                                      Instant createdAt, Instant updatedAt) {
        return new Reservation(id, orderId, status, lines, rejectionReason, rejectionDetail, createdAt, updatedAt);
    }

    /** Libera la reserva. Es idempotente: solo cambia de estado si estaba RESERVED. */
    public Reservation release(Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        if (status != ReservationStatus.RESERVED) {
            return this;
        }
        return new Reservation(id, orderId, ReservationStatus.RELEASED, lines, null, null, createdAt, clock.instant());
    }

    /** Indica si la reserva mantiene stock apartado. */
    public boolean holdsStock() {
        return status == ReservationStatus.RESERVED;
    }

    private static Reservation rejected(UUID orderId, List<ReservationLine> lines, RejectionReason reason,
                                        String detail, Instant now) {
        return new Reservation(UUID.randomUUID(), orderId, ReservationStatus.REJECTED, lines, reason, detail, now, now);
    }

    /** Agrupa las líneas del mismo producto sumando sus cantidades. */
    private static List<ReservationLine> mergeSameProduct(List<ReservationLine> requested, UUID orderId) {
        if (requested.isEmpty()) {
            throw new InvalidReservationException("a reservation needs at least one line, order " + orderId);
        }
        Map<String, Integer> quantityByProduct = new LinkedHashMap<>();
        for (ReservationLine line : requested) {
            quantityByProduct.merge(line.productId(), line.quantity(), Math::addExact);
        }
        return quantityByProduct.entrySet().stream()
                .map(entry -> new ReservationLine(entry.getKey(), entry.getValue()))
                .toList();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public List<ReservationLine> getLines() {
        return lines;
    }

    /** Motivo del rechazo; vacío si no fue rechazada. */
    public Optional<RejectionReason> getRejectionReason() {
        return Optional.ofNullable(rejectionReason);
    }

    public Optional<String> getRejectionDetail() {
        return Optional.ofNullable(rejectionDetail);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
