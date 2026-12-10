package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import com.acme.ecommerce.payment.infrastructure.messaging.EventTypes;
import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 * Lo único que sabe de Kafka: coge un evento de la bandeja de salida y lo envía por SU canal.
 * Un canal (y un topic) por tipo de evento.
 */
@ApplicationScoped
public class KafkaEventSender {

    /** Máximo que esperamos la confirmación de Kafka antes de rendirnos. */
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final Emitter<Record<String, PaymentCompleted>> paymentCompletedEmitter;
    private final Emitter<Record<String, PaymentFailed>> paymentFailedEmitter;
    private final Emitter<Record<String, PaymentRefunded>> paymentRefundedEmitter;   // bloque 7d

    public KafkaEventSender(
            @Channel("payment-completed-out") Emitter<Record<String, PaymentCompleted>> paymentCompletedEmitter,
            @Channel("payment-failed-out") Emitter<Record<String, PaymentFailed>> paymentFailedEmitter,
            @Channel("payment-refunded-out") Emitter<Record<String, PaymentRefunded>> paymentRefundedEmitter) {
        this.paymentCompletedEmitter = paymentCompletedEmitter;
        this.paymentFailedEmitter = paymentFailedEmitter;
        this.paymentRefundedEmitter = paymentRefundedEmitter;
    }

    /**
     * Envía UN evento y ESPERA (bloqueando este worker thread) a que Kafka confirme (acks=all).
     * Si Kafka no confirma a tiempo, lanza una RuntimeException.
     */
    public void send(String eventType, String key, byte[] payload) {
        switch (eventType) {
            case EventTypes.PAYMENT_COMPLETED ->
                    await(paymentCompletedEmitter.send(Record.of(key, decode(eventType, () -> PaymentCompleted.fromByteBuffer(ByteBuffer.wrap(payload))))));
            case EventTypes.PAYMENT_FAILED ->
                    await(paymentFailedEmitter.send(Record.of(key, decode(eventType, () -> PaymentFailed.fromByteBuffer(ByteBuffer.wrap(payload))))));
            case EventTypes.PAYMENT_REFUNDED ->
                    await(paymentRefundedEmitter.send(Record.of(key, decode(eventType, () -> PaymentRefunded.fromByteBuffer(ByteBuffer.wrap(payload))))));
            default -> throw new IllegalArgumentException("Unknown event type: " + eventType);
        }
    }

    private static void await(CompletionStage<Void> kafkaAck) {
        kafkaAck.toCompletableFuture()
                .orTimeout(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .join();
    }

    /** fromByteBuffer() lo generó Avro: el camino inverso de toByteBuffer(). */
    @FunctionalInterface
    private interface AvroDecoder<T> {
        T decode() throws IOException;
    }

    private static <T> T decode(String eventType, AvroDecoder<T> decoder) {
        try {
            return decoder.decode();
        } catch (IOException e) {
            throw new UncheckedIOException("Corrupt " + eventType + " payload in the outbox", e);
        }
    }
}
