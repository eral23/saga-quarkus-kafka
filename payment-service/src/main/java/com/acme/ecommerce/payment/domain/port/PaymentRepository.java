package com.acme.ecommerce.payment.domain.port;

import com.acme.ecommerce.payment.domain.model.Payment;

import java.util.Optional;
import java.util.UUID;

/** Puerto de salida para la persistencia de los cobros. */
public interface PaymentRepository {

    void save(Payment payment);

    /** Busca el cobro asociado a un pedido. */
    Optional<Payment> findByOrderId(UUID orderId);
}
