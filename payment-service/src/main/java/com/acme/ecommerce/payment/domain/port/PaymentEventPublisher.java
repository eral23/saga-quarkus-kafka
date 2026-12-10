package com.acme.ecommerce.payment.domain.port;

import com.acme.ecommerce.payment.domain.model.Payment;

/**
 * Puerto de salida (Hexagonal): "anuncia el resultado de un cobro".
 * El dominio y el caso de uso no saben si detrás hay un Outbox, Kafka o una paloma mensajera.
 */
public interface PaymentEventPublisher {

    /** El cobro se hizo (Payment COMPLETED). */
    void publishPaymentCompleted(Payment payment);

    /** El negocio rechazó el cobro (Payment FAILED). */
    void publishPaymentFailed(Payment payment);

    /** Se devolvió el dinero (Payment REFUNDED, bloque 7d). */
    void publishPaymentRefunded(Payment payment);
}
