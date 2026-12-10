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

/**
 * Adaptador de salida (Hexagonal): "publicar" = dejar el evento en la bandeja de salida (outbox_events).
 * El cartero (OutboxRelay) lo llevará a Kafka después.
 */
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

    /** MANDATORY: sin la transacción del caso de uso, falla en el acto (el evento debe guardarse JUNTO al pago). */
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

    /** Bloque 7d: igual que los otros dos. El REFUNDED y su anuncio se guardan JUNTOS, o ninguno. */
    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void publishPaymentRefunded(Payment payment) {
        PaymentRefunded event = mapper.toPaymentRefunded(payment, UUID.randomUUID());
        store(event.getEventId(), payment, EventTypes.PAYMENT_REFUNDED, toAvroBytes(event::toByteBuffer, event.getEventId()));
    }

    /**
     * key = orderId (lo pide el contrato), aunque el evento hable de un pago.
     * created_at = AHORA (cuándo se escribió la nota), no occurredAt (cuándo se cobró): una respuesta REPETIDA
     * (bloque 6d) lleva el occurredAt antiguo del cobro y, si no, se colaría delante de notas más nuevas.
     */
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
