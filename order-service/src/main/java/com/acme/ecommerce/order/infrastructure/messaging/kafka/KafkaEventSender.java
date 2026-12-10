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
 * Lo único que sabe de Kafka: coge una nota de la bandeja de salida (un evento o un comando) y la envía por su canal.
 * Ya NO implementa el puerto OrderEventPublisher (si lo hiciera, habría DOS implementaciones
 * y CDI no sabría cuál inyectar en OrderService).
 *
 * Canales (y topics):
 * - order-created-out      -> order-created       (el evento, un solo tipo)
 * - inventory-commands-out -> inventory-commands  (ReserveStock y ReleaseStock: VARIOS tipos, por eso SpecificRecord)
 * - payment-commands-out   -> payment-commands    (ChargePayment y, desde el bloque 7d, RefundPayment: el MISMO topic,
 *                                                  así un "devuelve" nunca adelanta a su "cobra")
 */
@ApplicationScoped
public class KafkaEventSender {

    /** Máximo que esperamos la confirmación de Kafka antes de rendirnos. */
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

    /**
     * Envía UNA nota y ESPERA (bloqueando este worker thread) a que Kafka confirme (acks=all).
     * Si Kafka no confirma a tiempo, lanza una RuntimeException.
     */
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

    /** fromByteBuffer() lo generó Avro: el camino inverso de toByteBuffer(). */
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
