package com.acme.ecommerce.order.infrastructure.messaging.outbox;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.port.OrderEventPublisher;
import com.acme.ecommerce.order.events.OrderCreated;
import com.acme.ecommerce.order.infrastructure.messaging.EventTypes;
import com.acme.ecommerce.order.infrastructure.messaging.kafka.OrderEventMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.UUID;

/** Publica los eventos del pedido mediante el patrón Outbox. */
@ApplicationScoped
public class OutboxOrderEventPublisher implements OrderEventPublisher {

    static final String AGGREGATE_TYPE_ORDER = "Order";

    private final OutboxEventRepository outbox;
    private final OrderEventMapper mapper;

    public OutboxOrderEventPublisher(OutboxEventRepository outbox, OrderEventMapper mapper) {
        this.outbox = outbox;
        this.mapper = mapper;
    }

    /** Requiere una transacción activa: el evento debe guardarse junto con el pedido. */
    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishOrderCreated(Order order) {
        OrderCreated event = mapper.toOrderCreated(order, UUID.randomUUID());

        outbox.persist(new OutboxEventEntity(
                event.getEventId(),
                AGGREGATE_TYPE_ORDER,
                order.getId(),
                EventTypes.ORDER_CREATED,
                toAvroBytes(event),
                event.getOccurredAt()));
    }

    /** Serializa el evento en formato Avro. */
    private static byte[] toAvroBytes(OrderCreated event) {
        try {
            ByteBuffer buffer = event.toByteBuffer();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not serialize OrderCreated " + event.getEventId(), e);
        }
    }
}
