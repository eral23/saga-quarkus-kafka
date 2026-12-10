package com.acme.ecommerce.order.infrastructure.messaging.kafka;

import com.acme.ecommerce.order.domain.model.Order;
import com.acme.ecommerce.order.events.OrderCreated;
import com.acme.ecommerce.order.events.OrderLineItem;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Traduce el dominio (Order) al contrato del evento (OrderCreated, generado desde order-created.avsc).
 * Es el mismo papel que OrderRestMapper (HTTP) y OrderEntityMapper (base de datos), pero para Kafka.
 */
@ApplicationScoped
public class OrderEventMapper {

    /** El contrato fija SIEMPRE 4 decimales para el dinero: decimal(19, 4). */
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

    /**
     * 49.90 -> 49.9000 (mismo valor, escrito con 4 decimales, como pide el contrato).
     * setScale SIN modo de redondeo: si algún día sobrara un decimal, lanza una excepción
     * en vez de cambiar el importe a escondidas.
     */
    private static BigDecimal toAvroMoney(BigDecimal amount) {
        return amount.setScale(AVRO_MONEY_SCALE);
    }
}
