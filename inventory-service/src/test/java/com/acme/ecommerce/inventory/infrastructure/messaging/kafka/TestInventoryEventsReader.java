package com.acme.ecommerce.inventory.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.events.StockRejected;
import com.acme.ecommerce.inventory.events.StockReleased;
import com.acme.ecommerce.inventory.events.StockReserved;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** SOLO para tests: hace de "orquestador" y lee las respuestas de Inventario, EN EL ORDEN en que llegan. */
@ApplicationScoped
public class TestInventoryEventsReader {

    private final List<ConsumerRecord<String, SpecificRecord>> received = new CopyOnWriteArrayList<>();

    @Incoming("test-inventory-events-in")
    public void onEvent(ConsumerRecord<String, SpecificRecord> record) {
        Log.infof("Test reader got %s key=%s partition=%d offset=%d",
                record.value().getSchema().getName(), record.key(), record.partition(), record.offset());
        received.add(record);
    }

    /** Las respuestas de un pedido, en orden de llegada. */
    public List<ConsumerRecord<String, SpecificRecord>> answersFor(UUID orderId) {
        return received.stream().filter(r -> orderId.equals(orderIdOf(r.value()))).toList();
    }

    /** Solo los nombres de tipo, p. ej. [StockReserved, StockReleased]. */
    public List<String> typesFor(UUID orderId) {
        return answersFor(orderId).stream().map(r -> r.value().getSchema().getName()).toList();
    }

    private static UUID orderIdOf(SpecificRecord event) {
        return switch (event) {
            case StockReserved reserved -> reserved.getOrderId();
            case StockRejected rejected -> rejected.getOrderId();
            case StockReleased released -> released.getOrderId();
            default -> null;
        };
    }
}
