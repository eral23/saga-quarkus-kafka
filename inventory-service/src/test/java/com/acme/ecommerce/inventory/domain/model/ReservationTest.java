package com.acme.ecommerce.inventory.domain.model;

import com.acme.ecommerce.inventory.domain.exception.InvalidReservationException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservationTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);
    private static final Clock LATER = Clock.fixed(Instant.parse("2026-11-26T10:05:00Z"), ZoneOffset.UTC);

    private static final Map<String, StockItem> SHELF = Map.of(
            "SKU-1001", new StockItem("SKU-1001", 10),
            "SKU-2002", new StockItem("SKU-2002", 1));

    @Test
    void enoughStockForEveryLine_isReserved() {
        Reservation reservation = Reservation.attempt(UUID.randomUUID(),
                List.of(new ReservationLine("SKU-1001", 3), new ReservationLine("SKU-2002", 1)), SHELF, CLOCK);

        assertEquals(ReservationStatus.RESERVED, reservation.getStatus());
        assertTrue(reservation.holdsStock());
        assertTrue(reservation.getRejectionReason().isEmpty());
        assertEquals(2, reservation.getLines().size());
    }

    @Test
    void oneLineShort_rejectsTheWholeOrder() {
        // SKU-1001 sí cabe (3 de 10), SKU-2002 no (2 de 1): TODO o NADA -> rechazado entero.
        Reservation reservation = Reservation.attempt(UUID.randomUUID(),
                List.of(new ReservationLine("SKU-1001", 3), new ReservationLine("SKU-2002", 2)), SHELF, CLOCK);

        assertEquals(ReservationStatus.REJECTED, reservation.getStatus());
        assertFalse(reservation.holdsStock());
        assertEquals(RejectionReason.OUT_OF_STOCK, reservation.getRejectionReason().orElseThrow());
        assertEquals("SKU-2002: requested 2, available 1", reservation.getRejectionDetail().orElseThrow());
    }

    @Test
    void anUnknownProduct_isRejected() {
        Reservation reservation = Reservation.attempt(UUID.randomUUID(),
                List.of(new ReservationLine("SKU-1001", 1), new ReservationLine("SKU-NOPE", 1)), SHELF, CLOCK);

        assertEquals(RejectionReason.UNKNOWN_PRODUCT, reservation.getRejectionReason().orElseThrow());
        assertEquals("unknown product SKU-NOPE", reservation.getRejectionDetail().orElseThrow());
    }

    @Test
    void theSameProductTwice_isAddedUp() {
        // 6 + 5 = 11 unidades de SKU-1001, y solo hay 10: si no sumáramos, cada línea "cabría" por separado.
        Reservation reservation = Reservation.attempt(UUID.randomUUID(),
                List.of(new ReservationLine("SKU-1001", 6), new ReservationLine("SKU-1001", 5)), SHELF, CLOCK);

        assertEquals(List.of(new ReservationLine("SKU-1001", 11)), reservation.getLines());
        assertEquals(RejectionReason.OUT_OF_STOCK, reservation.getRejectionReason().orElseThrow());
    }

    @Test
    void releasingAReservation_freesIt_andReleasingAgainChangesNothing() {
        Reservation reserved = Reservation.attempt(UUID.randomUUID(),
                List.of(new ReservationLine("SKU-1001", 3)), SHELF, CLOCK);

        Reservation released = reserved.release(LATER);
        assertEquals(ReservationStatus.RELEASED, released.getStatus());
        assertFalse(released.holdsStock());
        assertEquals(reserved.getLines(), released.getLines(), "the coat-check ticket is kept");
        assertEquals(LATER.instant(), released.getUpdatedAt());

        assertSame(released, released.release(LATER), "idempotent: a second release changes nothing");
    }

    @Test
    void releasingARejection_changesNothing_becauseNothingWasHeld() {
        Reservation rejected = Reservation.attempt(UUID.randomUUID(),
                List.of(new ReservationLine("SKU-2002", 5)), SHELF, CLOCK);

        assertSame(rejected, rejected.release(LATER));
    }

    @Test
    void aTombstone_isReleasedAndHoldsNothing() {
        Reservation tombstone = Reservation.releasedWithoutReservation(UUID.randomUUID(), CLOCK);

        assertEquals(ReservationStatus.RELEASED, tombstone.getStatus());
        assertTrue(tombstone.getLines().isEmpty());
        assertFalse(tombstone.holdsStock());
    }

    @Test
    void impossibleRequests_areInvalid_notRejected() {
        // Datos ROTOS (-> DLQ), no un "no" del negocio (-> StockRejected).
        assertThrows(InvalidReservationException.class, () ->
                Reservation.attempt(UUID.randomUUID(), List.of(), SHELF, CLOCK));
        assertThrows(InvalidReservationException.class, () -> new ReservationLine("SKU-1001", 0));
        assertThrows(InvalidReservationException.class, () -> new ReservationLine(" ", 1));
    }
}
