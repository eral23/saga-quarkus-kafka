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

/** Envía a Kafka los eventos del Outbox. Todos comparten topic para conservar el orden por pedido. */
@ApplicationScoped
public class KafkaEventSender {

    /** Tiempo máximo de espera de la confirmación de Kafka. */
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final Emitter<Record<String, SpecificRecord>> inventoryEventsEmitter;

    public KafkaEventSender(@Channel("inventory-events-out") Emitter<Record<String, SpecificRecord>> inventoryEventsEmitter) {
        this.inventoryEventsEmitter = inventoryEventsEmitter;
    }

    /** Envía un evento y espera la confirmación de Kafka. Lanza una excepción si no se recibe a tiempo. */
    public void send(String eventType, String key, byte[] payload) {
        SpecificRecord event = decode(eventType, payload);
        inventoryEventsEmitter.send(Record.of(key, event))
                .toCompletableFuture()
                .orTimeout(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .join();
    }

    /** Deserializa un evento Avro según su tipo. */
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
