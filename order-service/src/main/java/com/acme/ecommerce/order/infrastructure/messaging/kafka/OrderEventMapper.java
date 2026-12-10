package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.events.OrderCreated;
import com.acme.ecommerce.order.events.OrderLineItem;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Convierte un pedido del dominio en el evento OrderCreated. */
@ApplicationScoped
public class OrderEventMapper {

    /** Escala definida en el contrato Avro: decimal(19, 4). */
    static final int AVRO_MONEY_SCALE = 4;

    public OrderCreated toOrderCreated(Order order, UUID eventId) {
        List<OrderLineItem> lines = order.getLines().stream()
                .map(line -> OrderLineItem.newBuilder()
                        .setProductId(line.productId())
                        .setQuantity(line.quantity())
                        .setUnitPrice(toAvroMoney(line.unitPrice()))
                        .build())
                .toList();

        return OrderCreated.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(order.getCreatedAt())
                .setOrderId(order.getId())
                .setCustomerId(order.getCustomerId())
                .setCurrency(order.getCurrency().getCurrencyCode())
                .setTotalAmount(toAvroMoney(order.getTotalAmount()))
                .setLines(lines)
                .build();
    }

    /** Ajusta la escala del importe sin redondear. */
    private static BigDecimal toAvroMoney(BigDecimal amount) {
        return amount.setScale(AVRO_MONEY_SCALE);
    }
}
