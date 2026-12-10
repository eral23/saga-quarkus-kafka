package com.acme.ecommerce.payment.infrastructure.messaging.outbox;

import com.acme.ecommerce.payment.domain.model.Payment;
import com.acme.ecommerce.payment.domain.port.PaymentEventPublisher;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.TransactionalException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;

@QuarkusTest
class OutboxTest {

    @Inject
    PaymentEventPublisher eventPublisher;

    @Test
    void publishing_withoutATransaction_isRejected() {
        Payment payment = Payment.charge(UUID.randomUUID(), UUID.randomUUID(), BigDecimal.TEN, "PEN",
                new BigDecimal("5000"), Clock.systemUTC());

        // MANDATORY: sin la transacción del caso de uso, el Outbox se niega a guardar el evento.
        assertThrows(TransactionalException.class, () -> eventPublisher.publishPaymentCompleted(payment));
    }
}
