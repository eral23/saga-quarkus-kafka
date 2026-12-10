package com.acme.ecommerce.payment.infrastructure.messaging.outbox;

import com.acme.ecommerce.payment.domain.model.Payment;
import com.acme.ecommerce.payment.domain.port.PaymentEventPublisher;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import com.acme.ecommerce.payment.infrastructure.messaging.EventTypes;
import com.acme.ecommerce.payment.infrastructure.messaging.PaymentEventMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.util.UUID;

/** Publica los eventos de pago mediante el patrón Outbox. */
@ApplicationScoped
public class OutboxPaymentEventPublisher implements PaymentEventPublisher {

    static final String AGGREGATE_TYPE_PAYMENT = "Payment";

    private final OutboxEventRepository outbox;
    private final PaymentEventMapper mapper;
    private final Clock clock;

    public OutboxPaymentEventPublisher(OutboxEventRepository outbox, PaymentEventMapper mapper, Clock clock) {
        this.outbox = outbox;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Requiere una transacción activa: el evento debe guardarse junto con el pago. */
    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishPaymentCompleted(Payment payment) {
        PaymentCompleted event = mapper.toPaymentCompleted(payment, UUID.randomUUID());
        store(event.getEventId(), payment, EventTypes.PAYMENT_COMPLETED, toAvroBytes(event::toByteBuffer, event.getEventId()));
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishPaymentFailed(Payment payment) {
        PaymentFailed event = mapper.toPaymentFailed(payment, UUID.randomUUID());
        store(event.getEventId(), payment, EventTypes.PAYMENT_FAILED, toAvroBytes(event::toByteBuffer, event.getEventId()));
    }

    /** Requiere una transacción activa. */
    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishPaymentRefunded(Payment payment) {
        PaymentRefunded event = mapper.toPaymentRefunded(payment, UUID.randomUUID());
        store(event.getEventId(), payment, EventTypes.PAYMENT_REFUNDED, toAvroBytes(event::toByteBuffer, event.getEventId()));
    }

    /** El orderId se usa como clave de Kafka. La fecha de creación es la actual, para conservar el orden de envío. */
    private void store(UUID eventId, Payment payment, String eventType, byte[] payload) {
        outbox.persist(new OutboxEventEntity(
                eventId,
                AGGREGATE_TYPE_PAYMENT,
                payment.getId(),
                payment.getOrderId().toString(),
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
