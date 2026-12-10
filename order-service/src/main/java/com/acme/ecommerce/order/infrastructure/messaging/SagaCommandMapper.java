package com.acme.ecommerce.order.infrastructure.messaging;

import com.acme.ecommerce.inventory.commands.ReleaseStock;
import com.acme.ecommerce.inventory.commands.ReserveStock;
import com.acme.ecommerce.inventory.commands.StockLine;
import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.domain.model.Refund;
import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.commands.RefundPayment;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Convierte el dominio en los comandos Avro de la saga. */
@ApplicationScoped
public class SagaCommandMapper {

    /** Escala definida en el contrato Avro: decimal(19, 4). */
    static final int AVRO_MONEY_SCALE = 4;

    /** Incluye únicamente productos y cantidades. */
    public ReserveStock toReserveStock(Order order, UUID commandId, Instant issuedAt) {
        Objects.requireNonNull(order, "order must not be null");
        return ReserveStock.newBuilder()
                .setCommandId(commandId)
                .setIssuedAt(issuedAt)
                .setOrderId(order.getId())
                .setLines(order.getLines().stream()
                        .map(line -> StockLine.newBuilder()
                                .setProductId(line.productId())
                                .setQuantity(line.quantity())
                                .build())
                        .toList())
                .build();
    }

    public ChargePayment toChargePayment(Order order, UUID commandId, Instant issuedAt) {
        Objects.requireNonNull(order, "order must not be null");
        return ChargePayment.newBuilder()
                .setCommandId(commandId)
                .setIssuedAt(issuedAt)
                .setOrderId(order.getId())
                .setCustomerId(order.getCustomerId())
                .setAmount(toAvroMoney(order.getTotalAmount()))
                .setCurrency(order.getCurrency().getCurrencyCode())
                .build();
    }

    public ReleaseStock toReleaseStock(UUID orderId, UUID commandId, Instant issuedAt) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return ReleaseStock.newBuilder()
                .setCommandId(commandId)
                .setIssuedAt(issuedAt)
                .setOrderId(orderId)
                .build();
    }

    /** No incluye el importe: payment-service es la fuente de verdad del cobro. */
    public RefundPayment toRefundPayment(Refund refund, UUID commandId, Instant issuedAt) {
        Objects.requireNonNull(refund, "refund must not be null");
        return RefundPayment.newBuilder()
                .setCommandId(commandId)
                .setIssuedAt(issuedAt)
                .setOrderId(refund.getOrderId())
                .setPaymentId(refund.getPaymentId())
                .setReason(refund.getReason())
                .build();
    }

    /** Ajusta la escala del importe sin redondear. */
    private static BigDecimal toAvroMoney(BigDecimal amount) {
        return amount.setScale(AVRO_MONEY_SCALE);
    }
}
