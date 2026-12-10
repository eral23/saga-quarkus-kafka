package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

/**
 * SOLO para tests: hace de "orquestador" y publica comandos en payment-commands,
 * para comprobar cómo reacciona el consumidor de Pagos.
 */
@ApplicationScoped
public class TestPaymentCommandsProducer {

    private final Emitter<Record<String, SpecificRecord>> emitter;

    public TestPaymentCommandsProducer(@Channel("test-payment-commands-out") Emitter<Record<String, SpecificRecord>> emitter) {
        this.emitter = emitter;
    }

    /** Envía y espera la confirmación de Kafka. */
    public void send(String key, SpecificRecord message) {
        emitter.send(Record.of(key, message)).toCompletableFuture().join();
    }
}
