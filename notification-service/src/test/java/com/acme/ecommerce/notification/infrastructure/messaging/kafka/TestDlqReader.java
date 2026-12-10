package com.acme.ecommerce.notification.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** SOLO para tests: lee la DLQ de Notificaciones y guarda lo que llega, para que los tests lo comprueben. */
@ApplicationScoped
public class TestDlqReader {

    private final List<ConsumerRecord<String, PaymentRefunded>> received = new CopyOnWriteArrayList<>();

    @Incoming("test-dlq-in")
    public void onDeadLetter(ConsumerRecord<String, PaymentRefunded> record) {
        if (record.value() != null) {
            Log.infof("DLQ received PaymentRefunded key=%s reason=%s", record.key(), header(record, "dead-letter-reason"));
            received.add(record);
        }
    }

    /** El PaymentRefunded de la DLQ con ese eventId. */
    public Optional<ConsumerRecord<String, PaymentRefunded>> findByEventId(UUID eventId) {
        return received.stream().filter(r -> eventId.equals(r.value().getEventId())).findFirst();
    }

    public static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
