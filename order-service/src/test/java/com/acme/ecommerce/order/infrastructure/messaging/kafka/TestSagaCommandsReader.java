package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.commands.ReleaseStock;
import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.commands.RefundPayment;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** SOLO para tests: hace de "Inventario" y de "Pagos" y LEE las órdenes que da el director de orquesta. */
@ApplicationScoped
public class TestSagaCommandsReader {

    private final List<ConsumerRecord<String, SpecificRecord>> received = new CopyOnWriteArrayList<>();

    @Incoming("test-inventory-commands-in")
    public void onInventoryCommand(ConsumerRecord<String, SpecificRecord> record) {
        log("inventory-commands", record);
        received.add(record);
    }

    @Incoming("test-payment-commands-in")
    public void onPaymentCommand(ConsumerRecord<String, SpecificRecord> record) {
        log("payment-commands", record);
        received.add(record);
    }

    public List<ReserveStock> reserveStockFor(UUID orderId) {
        return commandsFor(orderId, ReserveStock.class);
    }

    public List<ChargePayment> chargePaymentFor(UUID orderId) {
        return commandsFor(orderId, ChargePayment.class);
    }

    public List<ReleaseStock> releaseStockFor(UUID orderId) {
        return commandsFor(orderId, ReleaseStock.class);
    }

    /** Bloque 7d: los "devuelve el cobro" que Ana mandó a Pagos. */
    public List<RefundPayment> refundPaymentFor(UUID orderId) {
        return commandsFor(orderId, RefundPayment.class);
    }

    /** Los comandos llevan key = orderId (lo pone el relay), así que filtramos por la key. */
    private <T> List<T> commandsFor(UUID orderId, Class<T> type) {
        return received.stream()
                .filter(r -> orderId.toString().equals(r.key()))
                .map(ConsumerRecord::value)
                .filter(type::isInstance)
                .map(type::cast)
                .toList();
    }

    private static void log(String topic, ConsumerRecord<String, SpecificRecord> record) {
        Log.infof("Test reader got %s on %s key=%s", record.value().getSchema().getName(), topic, record.key());
    }
}
