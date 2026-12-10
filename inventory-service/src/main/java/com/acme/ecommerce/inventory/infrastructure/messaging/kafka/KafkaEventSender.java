package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import com.acme.ecommerce.inventory.infrastructure.messaging.EventTypes;
import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;

/**
 * Lo único que sabe de Kafka: coge un evento de la bandeja de salida y lo envía.
 * DIFERENCIA con Pagos: aquí hay UN solo canal (y un solo topic, inventory-events) para los TRES tipos,
 * porque las respuestas de un mismo pedido necesitan llegar EN ORDEN (StockReserved antes que StockReleased).
 * Por eso el emisor es de SpecificRecord (la "madre" de todas las clases generadas por Avro), no de un tipo concreto.
 */
@ApplicationScoped
public class KafkaEventSender {

    /** Máximo que esperamos la confirmación de Kafka antes de rendirnos. */
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final Emitter<Record<String, SpecificRecord>> inventoryEventsEmitter;

    public KafkaEventSender(@Channel("inventory-events-out") Emitter<Record<String, SpecificRecord>> inventoryEventsEmitter) {
        this.inventoryEventsEmitter = inventoryEventsEmitter;
    }

    /**
     * Envía UN evento y ESPERA (bloqueando este worker thread) a que Kafka confirme (acks=all).
     * Si Kafka no confirma a tiempo, lanza una RuntimeException.
     */
    public void send(String eventType, String key, byte[] payload) {
        SpecificRecord event = decode(eventType, payload);
        inventoryEventsEmitter.send(Record.of(key, event))
                .toCompletableFuture()
                .orTimeout(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .join();
    }

    /** fromByteBuffer() lo generó Avro: el camino inverso de toByteBuffer(). Cada tipo tiene el suyo. */
    private static SpecificRecord decode(String eventType, byte[] payload) {
        ByteBuffer bytes = ByteBuffer.wrap(payload);
        try {
            return switch (eventType) {
                case EventTypes.STOCK_RESERVED -> StockReserved.fromByteBuffer(bytes);
                case EventTypes.STOCK_REJECTED -> StockRejected.fromByteBuffer(bytes);
                case EventTypes.STOCK_RELEASED -> StockReleased.fromByteBuffer(bytes);
                default -> throw new IllegalArgumentException("Unknown event type: " + eventType);
            };
        } catch (IOException e) {
            throw new UncheckedIOException("Corrupt " + eventType + " payload in the outbox", e);
        }
    }
}
