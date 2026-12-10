package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

/**
 * SOLO para tests: hace de "payment-service" y publica PaymentCompleted / PaymentFailed / PaymentRefunded (7d),
 * para comprobar cómo reacciona el consumidor de Order Service.
 */
@ApplicationScoped
public class TestPaymentEventsProducer {

    private final Emitter<Record<String, PaymentCompleted>> completedEmitter;
    private final Emitter<Record<String, PaymentFailed>> failedEmitter;
    private final Emitter<Record<String, PaymentRefunded>> refundedEmitter;

    public TestPaymentEventsProducer(
            @Channel("test-payment-completed-out") Emitter<Record<String, PaymentCompleted>> completedEmitter,
            @Channel("test-payment-failed-out") Emitter<Record<String, PaymentFailed>> failedEmitter,
            @Channel("test-payment-refunded-out") Emitter<Record<String, PaymentRefunded>> refundedEmitter) {
        this.completedEmitter = completedEmitter;
        this.failedEmitter = failedEmitter;
        this.refundedEmitter = refundedEmitter;
    }

    /** Envía y espera la confirmación de Kafka. */
    public void send(String key, PaymentCompleted event) {
        completedEmitter.send(Record.of(key, event)).toCompletableFuture().join();
    }

    public void send(String key, PaymentFailed event) {
        failedEmitter.send(Record.of(key, event)).toCompletableFuture().join();
    }

    public void send(String key, PaymentRefunded event) {
        refundedEmitter.send(Record.of(key, event)).toCompletableFuture().join();
    }
}
