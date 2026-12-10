package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

/** Simula las respuestas de inventory-service durante las pruebas. */
@ApplicationScoped
public class TestInventoryEventsProducer {

    private final Emitter<Record<String, SpecificRecord>> emitter;

    public TestInventoryEventsProducer(@Channel("test-inventory-events-out") Emitter<Record<String, SpecificRecord>> emitter) {
        this.emitter = emitter;
    }

    /** Envía y espera la confirmación de Kafka. */
    public void send(String key, SpecificRecord event) {
        emitter.send(Record.of(key, event)).toCompletableFuture().join();
    }
}
