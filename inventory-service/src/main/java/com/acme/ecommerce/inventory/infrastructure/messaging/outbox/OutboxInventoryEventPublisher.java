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

/**
 * Adaptador de salida (Hexagonal): "responder" = dejar el evento en la bandeja de salida (outbox_events),
 * EN LA MISMA TRANSACCIÓN que el cambio de stock. El cartero (OutboxRelay, bloque 6c-2) lo llevará a Kafka.
 */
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

    /** MANDATORY: sin la transacción del caso de uso, falla en el acto (el evento debe guardarse JUNTO al stock). */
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

    /**
     * key = orderId (lo pide el contrato): así TODAS las respuestas de un pedido van a la misma partición
     * de inventory-events y llegan en orden (StockReserved antes que StockReleased).
     * created_at = AHORA (cuándo se escribió la nota), no occurredAt: el relay envía por orden de llegada a la
     * bandeja, y una respuesta REPETIDA lleva el occurredAt antiguo del hecho.
     */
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

    /** Lo que hace toByteBuffer() (lo generó Avro en cada clase de evento): convertir el evento en bytes. */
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
