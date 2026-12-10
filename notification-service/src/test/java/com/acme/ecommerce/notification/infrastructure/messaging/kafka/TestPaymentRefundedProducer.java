package com.acme.ecommerce.notification.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

/** Simula los eventos de payment-service durante las pruebas. */
@ApplicationScoped
public class TestPaymentRefundedProducer {

    private final Emitter<Record<String, PaymentRefunded>> emitter;

    public TestPaymentRefundedProducer(@Channel("test-payment-refunded-out") Emitter<Record<String, PaymentRefunded>> emitter) {
        this.emitter = emitter;
    }

    /** Envía y espera la confirmación de Kafka. */
    public void send(PaymentRefunded event) {
        send(event.getOrderId().toString(), event);
    }

    public void send(String key, PaymentRefunded event) {
        emitter.send(Record.of(key, event)).toCompletableFuture().join();
    }
}
