package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** SOLO para tests: lee las DLQs de Order Service y guarda lo que llega, para que los tests lo comprueben. */
@ApplicationScoped
public class TestDlqReader {

    private final List<ConsumerRecord<String, PaymentCompleted>> completed = new CopyOnWriteArrayList<>();
    private final List<ConsumerRecord<String, PaymentFailed>> failed = new CopyOnWriteArrayList<>();
    private final List<ConsumerRecord<String, SpecificRecord>> inventory = new CopyOnWriteArrayList<>();
    private final List<ConsumerRecord<String, PaymentRefunded>> refunded = new CopyOnWriteArrayList<>();

    @Incoming("test-payment-completed-dlq-in")
    public void onCompletedDeadLetter(ConsumerRecord<String, PaymentCompleted> record) {
        if (record.value() != null) {
            Log.infof("DLQ received PaymentCompleted key=%s reason=%s", record.key(), header(record, "dead-letter-reason"));
            completed.add(record);
        }
    }

    @Incoming("test-payment-failed-dlq-in")
    public void onFailedDeadLetter(ConsumerRecord<String, PaymentFailed> record) {
        if (record.value() != null) {
            Log.infof("DLQ received PaymentFailed key=%s reason=%s", record.key(), header(record, "dead-letter-reason"));
            failed.add(record);
        }
    }

    /** Bloque 6e: la DLQ de las respuestas de Inventario (varios tipos, en Avro). */
    @Incoming("test-inventory-events-dlq-in")
    public void onInventoryDeadLetter(ConsumerRecord<String, SpecificRecord> record) {
        if (record.value() != null) {
            Log.infof("DLQ received %s key=%s reason=%s", record.value().getSchema().getName(), record.key(),
                    header(record, "dead-letter-reason"));
            inventory.add(record);
        }
    }

    /** Bloque 7d: la DLQ de los PaymentRefunded que Order Service no pudo aceptar. */
    @Incoming("test-payment-refunded-dlq-in")
    public void onRefundedDeadLetter(ConsumerRecord<String, PaymentRefunded> record) {
        if (record.value() != null) {
            Log.infof("DLQ received PaymentRefunded key=%s reason=%s", record.key(), header(record, "dead-letter-reason"));
            refunded.add(record);
        }
    }

    public Optional<ConsumerRecord<String, PaymentCompleted>> findCompleted(UUID eventId) {
        return completed.stream().filter(r -> r.value().getEventId().equals(eventId)).findFirst();
    }

    public Optional<ConsumerRecord<String, PaymentFailed>> findFailed(UUID eventId) {
        return failed.stream().filter(r -> r.value().getEventId().equals(eventId)).findFirst();
    }

    public Optional<ConsumerRecord<String, PaymentRefunded>> findRefunded(UUID eventId) {
        return refunded.stream().filter(r -> r.value().getEventId().equals(eventId)).findFirst();
    }

    public Optional<ConsumerRecord<String, SpecificRecord>> findInventory(String key) {
        return inventory.stream().filter(r -> key.equals(r.key())).findFirst();
    }

    public static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
