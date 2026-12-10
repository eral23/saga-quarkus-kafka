package com.acme.ecommerce.notification.infrastructure.messaging.kafka;

import com.acme.ecommerce.notification.domain.exception.InvalidNotificationException;
import com.acme.ecommerce.notification.infrastructure.persistence.panache.SentNotificationEntity;
import com.acme.ecommerce.notification.infrastructure.persistence.panache.SentNotificationEntityRepository;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.MockMailbox;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.ext.mail.MailMessage;
import jakarta.inject.Inject;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bloque 7d-6: Notificaciones avisa al cliente cuando Pagos le devuelve el dinero. Con Kafka de verdad:
 * el test hace de Pagos (publica PaymentRefunded) y mira el buzón SIMULADO (MockMailbox) y la bandeja de enviados.
 * Regla: un cobro devuelto = UN correo, llegue el evento como llegue.
 */
@QuarkusTest
class RefundEmailFlowTest {

    @Inject
    TestPaymentRefundedProducer pagos;

    @Inject
    TestDlqReader dlq;

    @Inject
    MockMailbox mailbox;

    @Inject
    SentNotificationEntityRepository sentTray;

    @Test
    void aRefund_sendsOneEmail_toTheCustomer_andNotesItInTheSentTray() {
        PaymentRefunded refund = aPaymentRefunded("99.8000", "PEN");

        pagos.send(refund);

        waitUntil(() -> rowsFor(refund) == 1);
        List<Mail> mails = mailsTo(refund);
        assertEquals(1, mails.size(), "one refund, one email");
        assertEquals("Te hemos devuelto 99.80 PEN", mails.get(0).getSubject());
        assertTrue(mails.get(0).getText().contains("Referencia de la devolución: " + refund.getPaymentId()));
        MailMessage delivered = mailbox.getMailMessagesSentTo(addressOf(refund)).get(0);
        assertEquals("reembolsos@example.com", delivered.getFrom(), "quarkus.mailer.from");

        SentNotificationEntity row = rowOf(refund);
        assertEquals(refund.getEventId(), row.getEventId(), "the event that caused the email");
        assertEquals(addressOf(refund), row.getRecipient());
        assertEquals(mails.get(0).getSubject(), row.getSubject());
    }

    @Test
    void theSameEventThreeTimes_sendsOnlyOneEmail() {
        PaymentRefunded refund = aPaymentRefunded("99.8000", "PEN");

        pagos.send(refund);
        pagos.send(refund);
        pagos.send(refund);
        sendTheBroomWagonBehind(refund);

        assertEquals(1, mailsTo(refund).size(), "the same event (same eventId, same paymentId) -> one email");
        assertEquals(1, rowsFor(refund));
    }

    @Test
    void pagosRepeatsItsAnswer_withANewEventId_stillSendsOnlyOneEmail() {
        // Pagos contesta con un eventId NUEVO cada vez que le repiten "reembolsa" (p. ej. un reenvío del sereno):
        // la entrada (eventId) es otra, pero la butaca (paymentId) es la misma.
        PaymentRefunded first = aPaymentRefunded("99.8000", "PEN");
        PaymentRefunded repeated = PaymentRefunded.newBuilder(first).setEventId(UUID.randomUUID()).build();

        pagos.send(first);
        pagos.send(repeated);
        sendTheBroomWagonBehind(first);

        assertEquals(1, mailsTo(first).size(), "one refunded payment -> one email, whatever the eventId");
        assertEquals(1, rowsFor(first));
        assertEquals(first.getEventId(), rowOf(first).getEventId(), "the tray keeps the event that sent the email");
    }

    @Test
    void aRefundWithImpossibleData_goesToTheDlq_andTheNextRefundStillGetsItsEmail() {
        PaymentRefunded poisoned = aPaymentRefunded("99.8000", "XYZ");

        pagos.send(poisoned);
        sendTheBroomWagonBehind(poisoned);

        waitUntil(() -> dlq.findByEventId(poisoned.getEventId()).isPresent());
        ConsumerRecord<String, PaymentRefunded> deadLetter = dlq.findByEventId(poisoned.getEventId()).orElseThrow();
        assertEquals(InvalidNotificationException.class.getName(),
                TestDlqReader.header(deadLetter, "dead-letter-exception-class-name"));
        String reason = TestDlqReader.header(deadLetter, "dead-letter-reason");
        assertTrue(reason != null && reason.contains("unknown currency XYZ"), "unexpected reason: " + reason);
        assertTrue(mailsTo(poisoned).isEmpty(), "no email with impossible data");
        assertEquals(0, rowsFor(poisoned));
    }

    // ----------------------------------------------------------------- ayudantes

    /**
     * El "coche escoba": otro reembolso con la MISMA key -> la misma partición -> se procesa DETRÁS de los anteriores.
     * Cuando su correo llega, sabemos que los mensajes de delante ya se procesaron (bien, repetidos o a la DLQ).
     */
    private void sendTheBroomWagonBehind(PaymentRefunded ahead) {
        PaymentRefunded broomWagon = aPaymentRefunded("1.0000", "PEN");
        pagos.send(ahead.getOrderId().toString(), broomWagon);
        waitUntil(() -> rowsFor(broomWagon) == 1);
    }

    /** La misma regla que el directorio falso: así comprobamos también la dirección. */
    private static String addressOf(PaymentRefunded refund) {
        return "cliente-" + refund.getCustomerId() + "@example.com";
    }

    private List<Mail> mailsTo(PaymentRefunded refund) {
        return mailbox.getMailsSentTo(addressOf(refund));
    }

    private long rowsFor(PaymentRefunded refund) {
        return QuarkusTransaction.requiringNew().call(() -> sentTray.count("paymentId", refund.getPaymentId()));
    }

    private SentNotificationEntity rowOf(PaymentRefunded refund) {
        return QuarkusTransaction.requiringNew().call(
                () -> sentTray.find("paymentId", refund.getPaymentId()).<SentNotificationEntity>firstResult());
    }

    private static void waitUntil(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!condition.getAsBoolean()) {
            assertTrue(Instant.now().isBefore(deadline), "timed out waiting for the consumer");
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static PaymentRefunded aPaymentRefunded(String amount, String currency) {
        return PaymentRefunded.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setPaymentId(UUID.randomUUID())
                .setOrderId(UUID.randomUUID())
                .setCustomerId(UUID.randomUUID())
                .setAmount(new BigDecimal(amount))
                .setCurrency(currency)
                .build();
    }
}
