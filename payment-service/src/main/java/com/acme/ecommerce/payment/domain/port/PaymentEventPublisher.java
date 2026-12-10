package com.acme.ecommerce.payment.domain.port;

import com.acme.ecommerce.payment.domain.model.Payment;

/** Puerto de salida para publicar los resultados de los cobros. */
public interface PaymentEventPublisher {

    /** Publica un cobro realizado. */
    void publishPaymentCompleted(Payment payment);

    /** Publica un cobro rechazado. */
    void publishPaymentFailed(Payment payment);

    /** Publica un reembolso. */
    void publishPaymentRefunded(Payment payment);
}
