package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

/**
 * SOLO para tests: hace de "orquestador" y publica comandos en inventory-commands,
 * para comprobar cómo reacciona el consumidor de Inventario.
 */
@ApplicationScoped
public class TestInventoryCommandsProducer {

    private final Emitter<Record<String, SpecificRecord>> emitter;

    public TestInventoryCommandsProducer(@Channel("test-inventory-commands-out") Emitter<Record<String, SpecificRecord>> emitter) {
        this.emitter = emitter;
    }

    /** Envía y espera la confirmación de Kafka. */
    public void send(String key, SpecificRecord message) {
        emitter.send(Record.of(key, message)).toCompletableFuture().join();
    }
}
