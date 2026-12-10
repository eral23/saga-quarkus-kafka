package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.inventory.commands.ReleaseStock;
import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.order.events.OrderCreated;
import com.acme.ecommerce.order.infrastructure.messaging.CommandTypes;
import com.acme.ecommerce.order.infrastructure.messaging.EventTypes;
import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.commands.RefundPayment;
import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.specific.SpecificRecord;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 * Envía a Kafka los mensajes del Outbox, cada tipo por su canal. Los comandos dirigidos a un mismo servicio
 * comparten topic para conservar el orden.
 */
@ApplicationScoped
public class KafkaEventSender {

    /** Tiempo máximo de espera de la confirmación de Kafka. */
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final Emitter<Record<String, OrderCreated>> orderCreatedEmitter;
    private final Emitter<Record<String, SpecificRecord>> inventoryCommandsEmitter;
    private final Emitter<Record<String, SpecificRecord>> paymentCommandsEmitter;

    public KafkaEventSender(
            @Channel("order-created-out") Emitter<Record<String, OrderCreated>> orderCreatedEmitter,
            @Channel("inventory-commands-out") Emitter<Record<String, SpecificRecord>> inventoryCommandsEmitter,
            @Channel("payment-commands-out") Emitter<Record<String, SpecificRecord>> paymentCommandsEmitter) {
        this.orderCreatedEmitter = orderCreatedEmitter;
        this.inventoryCommandsEmitter = inventoryCommandsEmitter;
        this.paymentCommandsEmitter = paymentCommandsEmitter;
    }

    /** Envía un mensaje y espera la confirmación de Kafka. Lanza una excepción si no se recibe a tiempo. */
    public void send(String messageType, String key, byte[] payload) {
        ByteBuffer bytes = ByteBuffer.wrap(payload);
        CompletionStage<Void> kafkaAck = switch (messageType) {
            case EventTypes.ORDER_CREATED ->
                    orderCreatedEmitter.send(Record.of(key, decode(messageType, () -> OrderCreated.fromByteBuffer(bytes))));
            case CommandTypes.RESERVE_STOCK ->
                    inventoryCommandsEmitter.send(Record.of(key, decode(messageType, () -> ReserveStock.fromByteBuffer(bytes))));
            case CommandTypes.RELEASE_STOCK ->
                    inventoryCommandsEmitter.send(Record.of(key, decode(messageType, () -> ReleaseStock.fromByteBuffer(bytes))));
            case CommandTypes.CHARGE_PAYMENT ->
                    paymentCommandsEmitter.send(Record.of(key, decode(messageType, () -> ChargePayment.fromByteBuffer(bytes))));
            case CommandTypes.REFUND_PAYMENT ->
                    paymentCommandsEmitter.send(Record.of(key, decode(messageType, () -> RefundPayment.fromByteBuffer(bytes))));
            default -> throw new IllegalArgumentException("Unknown message type: " + messageType);
        };
        kafkaAck.toCompletableFuture()
                .orTimeout(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .join();
    }

    /** Deserialización de un mensaje Avro. */
    @FunctionalInterface
    private interface AvroDecoder<T> {
        T decode() throws IOException;
    }

    private static <T> T decode(String messageType, AvroDecoder<T> decoder) {
        try {
            return decoder.decode();
        } catch (IOException e) {
            throw new UncheckedIOException("Corrupt " + messageType + " payload in the outbox", e);
        }
    }
}
