package com.acme.ecommerce.notification.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.MockMailbox;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** La ALARMA (mejora 3): si un mensaje cae en la cesta (la DLQ), el equipo recibe un correo. */
@QuarkusTest
class DeadLetterAlarmTest {

    @Inject
    TestPaymentRefundedProducer pagos;

    @Inject
    MockMailbox mailbox;

    @Test
    void aMessageInTheDlq_sendsAnEmailToTheTeam() {
        PaymentRefunded broken = aRefundInAnUnknownCurrency();    // moneda "XYZ": imposible de procesar

        pagos.send(broken);

        Mail alarm = waitForTheAlarmAbout(broken.getOrderId());
        assertTrue(alarm.getSubject().contains("payment-refunded-notification-dlq"), "el asunto dice en qué cesta cayó");
        assertTrue(alarm.getText().contains("unknown currency XYZ"), "el texto dice por qué");
    }

    // ----------------------------------------------------------------- ayudantes (ya hechos)

    /** Espera (hasta 20 s) a que el equipo reciba un correo que hable de ESE pedido. */
    private Mail waitForTheAlarmAbout(UUID orderId) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Optional<Mail> alarm = mailbox.getMailsSentTo("equipo@example.com").stream()
                    .filter(mail -> mail.getText().contains(orderId.toString()))
                    .findFirst();
            if (alarm.isPresent()) {
                return alarm.get();
            }
            pause();
        }
        return fail("El mensaje cayó en la cesta y NADIE avisó al equipo");
    }

    private static void pause() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static PaymentRefunded aRefundInAnUnknownCurrency() {
        return PaymentRefunded.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setPaymentId(UUID.randomUUID())
                .setOrderId(UUID.randomUUID())
                .setCustomerId(UUID.randomUUID())
                .setAmount(new BigDecimal("99.8000"))
                .setCurrency("XYZ")
                .build();
    }
}
