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

/**
 * Traduce el dominio (Order) a los COMANDOS de la saga (clases generadas desde las COPIAS de los .avsc:
 * los contratos son de quien RECIBE el comando, Inventario y Pagos).
 * Vive en "messaging" y no en "messaging.kafka": no sabe nada de Kafka, solo traduce.
 */
@ApplicationScoped
public class SagaCommandMapper {

    /** El contrato fija SIEMPRE 4 decimales para el dinero: decimal(19, 4). */
    static final int AVRO_MONEY_SCALE = 4;

    /** Solo productos y cantidades: a Inventario los precios no le importan (contrato mínimo). */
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

    /** Sin líneas: el ticket del guardarropa. Inventario ya sabe qué apartó (es su fuente de verdad). */
    public ReleaseStock toReleaseStock(UUID orderId, UUID commandId, Instant issuedAt) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        return ReleaseStock.newBuilder()
                .setCommandId(commandId)
                .setIssuedAt(issuedAt)
                .setOrderId(orderId)
                .build();
    }

    /** Sin importe: quien sabe cuánto cobró es quien cobró (Pagos). Basta con decir QUÉ cobro devolver. */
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

    /** 99.8 -> 99.8000. setScale SIN redondeo: si sobrara un decimal, excepción en vez de cambiar el importe. */
    private static BigDecimal toAvroMoney(BigDecimal amount) {
        return amount.setScale(AVRO_MONEY_SCALE);
    }
}
