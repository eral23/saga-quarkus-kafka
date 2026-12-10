package com.acme.ecommerce.order.infrastructure.messaging.outbox;

import com.acme.ecommerce.inventory.commands.ReleaseStock;
import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.Refund;
import com.acme.ecommerce.order.domain.port.SagaCommandPublisher;
import com.acme.ecommerce.order.infrastructure.messaging.CommandTypes;
import com.acme.ecommerce.order.infrastructure.messaging.SagaCommandMapper;
import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.commands.RefundPayment;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Envía los comandos de la saga mediante el patrón Outbox, en la misma transacción que el cambio de estado. */
@ApplicationScoped
public class OutboxSagaCommandPublisher implements SagaCommandPublisher {

    private final OutboxEventRepository outbox;
    private final SagaCommandMapper mapper;
    private final Clock clock;

    public OutboxSagaCommandPublisher(OutboxEventRepository outbox, SagaCommandMapper mapper, Clock clock) {
        this.outbox = outbox;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Requiere una transacción activa. */
    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void sendReserveStock(Order order) {
        UUID commandId = UUID.randomUUID();
        Instant now = clock.instant();
        ReserveStock command = mapper.toReserveStock(order, commandId, now);
        store(commandId, order.getId(), CommandTypes.RESERVE_STOCK, command::toByteBuffer, now);
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void sendChargePayment(Order order) {
        UUID commandId = UUID.randomUUID();
        Instant now = clock.instant();
        ChargePayment command = mapper.toChargePayment(order, commandId, now);
        store(commandId, order.getId(), CommandTypes.CHARGE_PAYMENT, command::toByteBuffer, now);
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void sendReleaseStock(UUID orderId) {
        UUID commandId = UUID.randomUUID();
        Instant now = clock.instant();
        ReleaseStock command = mapper.toReleaseStock(orderId, commandId, now);
        store(commandId, orderId, CommandTypes.RELEASE_STOCK, command::toByteBuffer, now);
    }

    /** Cada envío genera un {@code commandId} nuevo, también en los reenvíos. */
    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void sendRefundPayment(Refund refund) {
        UUID commandId = UUID.randomUUID();
        Instant now = clock.instant();
        RefundPayment command = mapper.toRefundPayment(refund, commandId, now);
        store(commandId, refund.getOrderId(), CommandTypes.REFUND_PAYMENT, command::toByteBuffer, now);
    }

    /** El orderId se usa como clave de Kafka para conservar el orden de los comandos de un pedido. */
    private void store(UUID commandId, UUID orderId, String commandType, AvroEncoder encoder, Instant now) {
        outbox.persist(new OutboxEventEntity(
                commandId,
                OutboxOrderEventPublisher.AGGREGATE_TYPE_ORDER,
                orderId,
                commandType,
                toAvroBytes(encoder, commandId),
                now));
    }

    /** Serialización de un mensaje Avro. */
    @FunctionalInterface
    private interface AvroEncoder {
        ByteBuffer encode() throws IOException;
    }

    private static byte[] toAvroBytes(AvroEncoder encoder, UUID commandId) {
        try {
            ByteBuffer buffer = encoder.encode();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not serialize command " + commandId, e);
        }
    }
}
