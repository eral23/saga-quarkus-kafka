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

/**
 * La DECISIÓN de Inventario sobre un pedido: RESERVED, REJECTED o RELEASED.
 * Un pedido tiene, como mucho, UNA reserva (UNIQUE order_id): es la "libreta" que Inventario consulta
 * antes de hacer nada, y la que usa para repetir su respuesta si le preguntan otra vez.
 * Inmutable, como Order y Payment.
 */
public final class Reservation {

    private final UUID id;
    private final UUID orderId;
    private final ReservationStatus status;
    private final List<ReservationLine> lines;          // lo que se pidió (si RESERVED: lo que está apartado)
    private final RejectionReason rejectionReason;      // solo si REJECTED; si no, null
    private final String rejectionDetail;               // solo si REJECTED; para personas, no para la lógica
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
     * Intenta reservar las líneas de un pedido con el stock que hay en el estante. TODO o NADA:
     * primero se comprueban TODAS las líneas, y solo si todas caben el resultado es RESERVED.
     * Igual que Payment.charge, hay dos tipos de "no":
     * <ul>
     *   <li><b>Datos imposibles</b> (sin líneas, cantidad 0...): InvalidReservationException -> DLQ.</li>
     *   <li><b>"No" del negocio</b> (no hay stock, producto desconocido): devuelve una reserva REJECTED,
     *       que se guarda y se anuncia con StockRejected. No lanza nada.</li>
     * </ul>
     * Este método NO toca el stock: solo decide. Sacar las unidades del estante es cosa del caso de uso.
     *
     * @param stockByProduct el stock de los productos pedidos; un producto que no está en el mapa NO existe.
     */
    public static Reservation attempt(UUID orderId, List<ReservationLine> requested,
                                      Map<String, StockItem> stockByProduct, Clock clock) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(requested, "requested must not be null");
        Objects.requireNonNull(stockByProduct, "stockByProduct must not be null");
        Objects.requireNonNull(clock, "clock must not be null");

        List<ReservationLine> lines = mergeSameProduct(requested, orderId);
        Instant now = clock.instant();

        // 1) ¿Existen TODOS los productos?
        for (ReservationLine line : lines) {
            if (!stockByProduct.containsKey(line.productId())) {
                return rejected(orderId, lines, RejectionReason.UNKNOWN_PRODUCT,
                        "unknown product " + line.productId(), now);
            }
        }
        // 2) ¿Hay unidades de TODOS? Comprobamos todos ANTES de apartar ninguno (todo o nada).
        for (ReservationLine line : lines) {
            StockItem stock = stockByProduct.get(line.productId());
            if (!stock.canSupply(line.quantity())) {
                return rejected(orderId, lines, RejectionReason.OUT_OF_STOCK,
                        line.productId() + ": requested " + line.quantity() + ", available " + stock.getAvailable(), now);
            }
        }
        return new Reservation(UUID.randomUUID(), orderId, ReservationStatus.RESERVED, lines, null, null, now, now);
    }

    /**
     * La "lápida": llega un ReleaseStock para un pedido del que NO hay reserva (p. ej. su ReserveStock acabó en la DLQ).
     * No hay nada que devolver, pero lo APUNTAMOS: si algún día alguien reenvía aquel ReserveStock desde la DLQ,
     * Inventario verá "este pedido ya está liberado" y no apartará stock para un pedido muerto.
     */
    public static Reservation releasedWithoutReservation(UUID orderId, Clock clock) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        Instant now = clock.instant();
        return new Reservation(UUID.randomUUID(), orderId, ReservationStatus.RELEASED, List.of(), null, null, now, now);
    }

    /** Reconstruye una reserva guardada (desde la base de datos). No aplica reglas de creación. */
    public static Reservation restore(UUID id, UUID orderId, ReservationStatus status, List<ReservationLine> lines,
                                      RejectionReason rejectionReason, String rejectionDetail,
                                      Instant createdAt, Instant updatedAt) {
        return new Reservation(id, orderId, status, lines, rejectionReason, rejectionDetail, createdAt, updatedAt);
    }

    /**
     * Compensación: libera la reserva. Idempotente:
     * - RESERVED -> RELEASED (una reserva NUEVA; las unidades las devuelve el caso de uso).
     * - RELEASED -> la misma (ya estaba liberada: nada que hacer).
     * - REJECTED -> la misma (no se apartó nada: nada que devolver).
     */
    public Reservation release(Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        if (status != ReservationStatus.RESERVED) {
            return this;
        }
        return new Reservation(id, orderId, ReservationStatus.RELEASED, lines, null, null, createdAt, clock.instant());
    }

    /** ¿Tiene unidades apartadas ahora mismo? */
    public boolean holdsStock() {
        return status == ReservationStatus.RESERVED;
    }

    private static Reservation rejected(UUID orderId, List<ReservationLine> lines, RejectionReason reason,
                                        String detail, Instant now) {
        return new Reservation(UUID.randomUUID(), orderId, ReservationStatus.REJECTED, lines, reason, detail, now, now);
    }

    /** Si el mismo producto aparece dos veces (2 + 3), se suma (5). Sin líneas = petición imposible. */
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

    /** Vacío salvo si la reserva fue REJECTED. */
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
