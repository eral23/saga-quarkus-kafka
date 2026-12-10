package com.acme.ecommerce.inventory.infrastructure.messaging.outbox;

import com.acme.ecommerce.inventory.domain.model.Reservation;
import com.acme.ecommerce.inventory.domain.port.InventoryEventPublisher;
import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.inventory.infrastructure.messaging.EventTypes;
import com.acme.ecommerce.inventory.infrastructure.messaging.InventoryEventMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.util.UUID;

/** Publica los eventos de inventario mediante el patrón Outbox. */
@ApplicationScoped
public class OutboxInventoryEventPublisher implements InventoryEventPublisher {

    static final String AGGREGATE_TYPE_RESERVATION = "Reservation";

    private final OutboxEventRepository outbox;
    private final InventoryEventMapper mapper;
    private final Clock clock;

    public OutboxInventoryEventPublisher(OutboxEventRepository outbox, InventoryEventMapper mapper, Clock clock) {
        this.outbox = outbox;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Requiere una transacción activa: el evento debe guardarse junto con el cambio de stock. */
    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishStockReserved(Reservation reservation) {
        StockReserved event = mapper.toStockReserved(reservation, UUID.randomUUID());
        store(event.getEventId(), reservation, EventTypes.STOCK_RESERVED,
                toAvroBytes(event::toByteBuffer, event.getEventId()));
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishStockRejected(Reservation reservation) {
        StockRejected event = mapper.toStockRejected(reservation, UUID.randomUUID());
        store(event.getEventId(), reservation, EventTypes.STOCK_REJECTED,
                toAvroBytes(event::toByteBuffer, event.getEventId()));
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishStockReleased(Reservation reservation) {
        StockReleased event = mapper.toStockReleased(reservation, UUID.randomUUID());
        store(event.getEventId(), reservation, EventTypes.STOCK_RELEASED,
                toAvroBytes(event::toByteBuffer, event.getEventId()));
    }

    /** El orderId se usa como clave de Kafka. La fecha de creación es la actual, para conservar el orden de envío. */
    private void store(UUID eventId, Reservation reservation, String eventType, byte[] payload) {
        outbox.persist(new OutboxEventEntity(
                eventId,
                AGGREGATE_TYPE_RESERVATION,
                reservation.getId(),
                reservation.getOrderId().toString(),
                eventType,
                payload,
                clock.instant()));
    }

    /** Serialización de un mensaje Avro. */
    @FunctionalInterface
    private interface AvroEncoder {
        ByteBuffer encode() throws IOException;
    }

    private static byte[] toAvroBytes(AvroEncoder encoder, UUID eventId) {
        try {
            ByteBuffer buffer = encoder.encode();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not serialize event " + eventId, e);
        }
    }
}
