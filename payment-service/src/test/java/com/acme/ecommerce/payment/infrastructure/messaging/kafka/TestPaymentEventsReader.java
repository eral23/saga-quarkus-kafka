package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** SOLO para tests: hace de "order-service" y lee lo que Pagos publica, para que los tests lo comprueben. */
@ApplicationScoped
public class TestPaymentEventsReader {

    private final List<ConsumerRecord<String, PaymentCompleted>> completed = new CopyOnWriteArrayList<>();
    private final List<ConsumerRecord<String, PaymentFailed>> failed = new CopyOnWriteArrayList<>();
    private final List<ConsumerRecord<String, PaymentRefunded>> refunded = new CopyOnWriteArrayList<>();   // bloque 7d

    @Incoming("test-payment-completed-in")
    public void onPaymentCompleted(ConsumerRecord<String, PaymentCompleted> record) {
        Log.infof("Test reader got PaymentCompleted key=%s orderId=%s", record.key(), record.value().getOrderId());
        completed.add(record);
    }

    @Incoming("test-payment-failed-in")
    public void onPaymentFailed(ConsumerRecord<String, PaymentFailed> record) {
        Log.infof("Test reader got PaymentFailed key=%s orderId=%s reason=%s",
                record.key(), record.value().getOrderId(), record.value().getReason());
        failed.add(record);
    }

    @Incoming("test-payment-refunded-in")
    public void onPaymentRefunded(ConsumerRecord<String, PaymentRefunded> record) {
        Log.infof("Test reader got PaymentRefunded key=%s orderId=%s amount=%s",
                record.key(), record.value().getOrderId(), record.value().getAmount());
        refunded.add(record);
    }

    public List<ConsumerRecord<String, PaymentRefunded>> refundedFor(UUID orderId) {
        return refunded.stream().filter(r -> r.value().getOrderId().equals(orderId)).toList();
    }

    public List<ConsumerRecord<String, PaymentCompleted>> completedFor(UUID orderId) {
        return completed.stream().filter(r -> r.value().getOrderId().equals(orderId)).toList();
    }

    public List<ConsumerRecord<String, PaymentFailed>> failedFor(UUID orderId) {
        return failed.stream().filter(r -> r.value().getOrderId().equals(orderId)).toList();
    }
}
