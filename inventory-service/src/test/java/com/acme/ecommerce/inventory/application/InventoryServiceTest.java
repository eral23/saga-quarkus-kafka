package com.acme.ecommerce.inventory.application;

import com.acme.ecommerce.inventory.domain.model.ReservationLine;
import com.acme.ecommerce.inventory.domain.model.ReservationStatus;
import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockRejectionReason;
import com.acme.ecommerce.inventory.infrastructure.messaging.outbox.OutboxEventEntity;
import com.acme.ecommerce.inventory.infrastructure.messaging.outbox.OutboxEventRepository;
import com.acme.ecommerce.inventory.infrastructure.persistence.panache.ReservationEntity;
import com.acme.ecommerce.inventory.infrastructure.persistence.panache.ReservationEntityRepository;
import com.acme.ecommerce.inventory.infrastructure.persistence.panache.StockItemEntity;
import com.acme.ecommerce.inventory.infrastructure.persistence.panache.StockItemEntityRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@QuarkusTest
class InventoryServiceTest {

    @Inject
    InventoryService inventory;

    @Inject
    StockItemEntityRepository stockItems;

    @Inject
    ReservationEntityRepository reservations;

    @Inject
    OutboxEventRepository outbox;

    @Test
    void reserve_takesTheUnits_andAnswersStockReserved() {
        String apples = aProductWith(10);
        String pears = aProductWith(5);
        UUID orderId = UUID.randomUUID();

        inventory.reserveStock(new ReserveStockCommand(orderId,
                List.of(new ReservationLine(apples, 3), new ReservationLine(pears, 5))));

        assertEquals(7, available(apples));
        assertEquals(0, available(pears));
        assertEquals(ReservationStatus.RESERVED, reservationOf(orderId).getStatus());
        assertEquals(List.of("StockReserved"), answersFor(orderId));
    }

    @Test
    void oneProductShort_reservesNothing_andAnswersStockRejected() {
        String apples = aProductWith(10);
        String pears = aProductWith(1);
        UUID orderId = UUID.randomUUID();

        inventory.reserveStock(new ReserveStockCommand(orderId,
                List.of(new ReservationLine(apples, 2), new ReservationLine(pears, 2))));

        assertEquals(10, available(apples), "all or nothing: the apples that DID fit are not taken either");
        assertEquals(1, available(pears));
        assertEquals(ReservationStatus.REJECTED, reservationOf(orderId).getStatus());
        assertEquals(List.of("StockRejected"), answersFor(orderId));
        assertEquals(StockRejectionReason.OUT_OF_STOCK, firstRejectionFor(orderId).getReason());
    }

    @Test
    void anUnknownProduct_answersStockRejectedWithUnknownProduct() {
        UUID orderId = UUID.randomUUID();

        inventory.reserveStock(new ReserveStockCommand(orderId, List.of(new ReservationLine("SKU-DOES-NOT-EXIST", 1))));

        assertEquals(StockRejectionReason.UNKNOWN_PRODUCT, firstRejectionFor(orderId).getReason());
    }

    @Test
    void aSecondReserveForTheSameOrder_takesNothing_butRepeatsTheAnswer() {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();
        ReserveStockCommand command = new ReserveStockCommand(orderId, List.of(new ReservationLine(apples, 2)));

        inventory.reserveStock(command);
        inventory.reserveStock(command);   // OTRO comando (otro commandId en Kafka) para el MISMO pedido

        assertEquals(8, available(apples), "the occupied seat: the second command must NOT take 2 more");
        assertEquals(List.of("StockReserved", "StockReserved"), answersFor(orderId), "...but it answers again");
        List<OutboxEventEntity> answers = outboxFor(orderId);
        assertNotEquals(answers.get(0).getId(), answers.get(1).getId(), "a repeated answer is a NEW event (new eventId)");
    }

    @Test
    void release_givesTheUnitsBack_andReleasingTwiceGivesThemBackOnlyOnce() {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();
        inventory.reserveStock(new ReserveStockCommand(orderId, List.of(new ReservationLine(apples, 4))));
        assertEquals(6, available(apples));

        inventory.releaseStock(orderId);
        inventory.releaseStock(orderId);

        assertEquals(10, available(apples), "back on the shelf ONCE, not 14");
        assertEquals(ReservationStatus.RELEASED, reservationOf(orderId).getStatus());
        assertEquals(List.of("StockReserved", "StockReleased", "StockReleased"), answersFor(orderId));
    }

    @Test
    void releasingARejectedOrder_givesNothingBack_butStillAnswersStockReleased() {
        String apples = aProductWith(1);
        UUID orderId = UUID.randomUUID();
        inventory.reserveStock(new ReserveStockCommand(orderId, List.of(new ReservationLine(apples, 5))));

        inventory.releaseStock(orderId);

        assertEquals(1, available(apples), "nothing was taken, so nothing is given back");
        assertEquals(ReservationStatus.REJECTED, reservationOf(orderId).getStatus());
        assertEquals(List.of("StockRejected", "StockReleased"), answersFor(orderId));
    }

    @Test
    void aReleaseWithoutAReservation_leavesATombstone_soALateReserveTakesNothing() {
        String apples = aProductWith(10);
        UUID orderId = UUID.randomUUID();

        inventory.releaseStock(orderId);   // p. ej. su ReserveStock acabó en la DLQ...
        inventory.reserveStock(new ReserveStockCommand(orderId, List.of(new ReservationLine(apples, 2))));   // ...y alguien lo reenvía

        assertEquals(10, available(apples), "no stock is held for a dead order");
        assertEquals(ReservationStatus.RELEASED, reservationOf(orderId).getStatus());
        assertEquals(List.of("StockReleased", "StockReleased"), answersFor(orderId));
    }

    // ----------------------------------------------------------------- ayudantes

    /** Cada test crea SUS productos (con un SKU único), así los tests no dependen unos de otros. */
    private String aProductWith(int available) {
        String productId = "TEST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        QuarkusTransaction.requiringNew().run(() -> stockItems.persist(new StockItemEntity(productId, available)));
        return productId;
    }

    private int available(String productId) {
        return QuarkusTransaction.requiringNew().call(() -> stockItems.findById(productId).getAvailable());
    }

    private ReservationEntity reservationOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> reservations.find("orderId", orderId).singleResult());
    }

    private List<OutboxEventEntity> outboxFor(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() ->
                outbox.list("messageKey = ?1 order by createdAt, id", orderId.toString()));
    }

    private List<String> answersFor(UUID orderId) {
        return outboxFor(orderId).stream().map(OutboxEventEntity::getEventType).toList();
    }

    private StockRejected firstRejectionFor(UUID orderId) {
        OutboxEventEntity note = outboxFor(orderId).stream()
                .filter(event -> event.getEventType().equals("StockRejected"))
                .findFirst().orElseThrow();
        try {
            return StockRejected.fromByteBuffer(ByteBuffer.wrap(note.getPayload()));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
