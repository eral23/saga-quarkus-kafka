package com.acme.ecommerce.payment.domain.port;

import com.acme.ecommerce.payment.domain.model.Payment;

import java.util.Optional;
import java.util.UUID;

/**
 * Puerto de salida (Hexagonal). El dominio dice QUÉ necesita; la infraestructura decide CÓMO.
 */
public interface PaymentRepository {

    void save(Payment payment);

    /**
     * El cobro de este pedido, si ya lo hay (la regla "un pedido se cobra una sola vez").
     * Devuelve el cobro entero, no solo "sí/no": así Pagos puede REPETIR su respuesta (bloque 6d).
     */
    Optional<Payment> findByOrderId(UUID orderId);
}
