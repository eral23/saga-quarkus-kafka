package com.acme.ecommerce.notification.domain.model;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * La NOTICIA, en el idioma de Notificaciones: "Pagos devolvió el dinero de este cobro".
 * Llega en el evento PaymentRefunded (contrato de Pagos). El consumidor la traduce a este record,
 * así el resto del servicio no depende de Avro ni de Kafka.
 *
 * @param eventId    id del evento que trajo la noticia (Pagos crea uno NUEVO cada vez que contesta)
 * @param orderId    el pedido
 * @param paymentId  el cobro devuelto: UN cobro se devuelve UNA vez (es la "butaca" de esta noticia)
 * @param customerId a quién avisar (el directorio de clientes da su correo)
 * @param amount     cuánto se devolvió (4 decimales en el contrato)
 * @param currency   código ISO 4217 (PEN, USD, JPY...)
 */
public record RefundedPayment(UUID eventId, UUID orderId, UUID paymentId, UUID customerId,
                              BigDecimal amount, String currency) {

    public RefundedPayment {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(paymentId, "paymentId must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
    }
}
