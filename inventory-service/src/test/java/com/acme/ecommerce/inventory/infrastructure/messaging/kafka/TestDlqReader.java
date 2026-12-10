package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** SOLO para tests: lee la DLQ de Inventario y guarda lo que llega, para que los tests lo comprueben. */
@ApplicationScoped
public class TestDlqReader {

    private final List<ConsumerRecord<String, SpecificRecord>> received = new CopyOnWriteArrayList<>();

    @Incoming("test-dlq-in")
    public void onDeadLetter(ConsumerRecord<String, SpecificRecord> record) {
        if (record.value() == null) {
            Log.warnf("DLQ record without a readable value key=%s offset=%d", record.key(), record.offset());
            return;
        }
        StringBuilder headers = new StringBuilder();
        for (Header header : record.headers()) {
            headers.append("\n    ").append(header.key()).append(" = ").append(headerText(header));
        }
        Log.infof("DLQ received %s key=%s headers:%s", record.value().getSchema().getName(), record.key(), headers);
        received.add(record);
    }

    /** El mensaje de la DLQ con esa key (las keys son orderIds únicos en cada test). */
    public Optional<ConsumerRecord<String, SpecificRecord>> findByKey(String key) {
        return received.stream().filter(r -> key.equals(r.key())).findFirst();
    }

    public static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : headerText(header);
    }

    private static String headerText(Header header) {
        return header.value() == null ? "null" : new String(header.value(), StandardCharsets.UTF_8);
    }
}
