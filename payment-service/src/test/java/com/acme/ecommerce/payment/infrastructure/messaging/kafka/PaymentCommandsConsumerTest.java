package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.domain.model.DeclineReason;
import com.acme.ecommerce.payment.domain.model.PaymentStatus;
import com.acme.ecommerce.payment.events.PaymentCompleted;
import com.acme.ecommerce.payment.events.PaymentFailed;
import com.acme.ecommerce.payment.events.PaymentFailureReason;
import com.acme.ecommerce.payment.infrastructure.messaging.inbox.ProcessedCommandRepository;
import com.acme.ecommerce.payment.infrastructure.messaging.outbox.OutboxEventRepository;
import com.acme.ecommerce.payment.infrastructure.persistence.panache.PaymentEntity;
import com.acme.ecommerce.payment.infrastructure.persistence.panache.PaymentEntityRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.apache.avro.specific.SpecificRecord;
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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class PaymentCommandsConsumerTest {

    @Inject
    TestPaymentCommandsProducer orchestrator;

    @Inject
    TestDlqReader dlq;

    @Inject
    TestPaymentEventsReader paymentEvents;

    @Inject
    PaymentEntityRepository payments;

    @Inject
    ProcessedCommandRepository inbox;

    @Inject
    OutboxEventRepository outbox;

    @Test
    void aChargePayment_isCharged_andAnsweredWithPaymentCompleted() {
        ChargePayment command = aChargePayment(UUID.randomUUID(), "PEN", new BigDecimal("99.8000"));
        String key = command.getOrderId().toString();

        orchestrator.send(key, command);

        // El cartero (OutboxRelay) lo lleva a Kafka en segundo plano: esperamos a que llegue.
        waitUntil(() -> !paymentEvents.completedFor(command.getOrderId()).isEmpty());
        ConsumerRecord<String, PaymentCompleted> answer = paymentEvents.completedFor(command.getOrderId()).get(0);
        PaymentEntity payment = paymentOf(command.getOrderId());

        assertEquals(key, answer.key(), "key = orderId");
        assertEquals(payment.getId(), answer.value().getPaymentId());
        assertEquals(0, command.getAmount().compareTo(answer.value().getAmount()), "compareTo, never equals");
        assertEquals(command.getCustomerId(), payment.getCustomerId(), "the customer comes from the command");
        assertEquals(1, inboxEntriesFor(command.getCommandId()));
        assertTrue(paymentEvents.failedFor(command.getOrderId()).isEmpty());
    }

    @Test
    void theSameCommandThreeTimes_isChargedOnce_andAnsweredOnce() {
        ChargePayment command = aChargePayment(UUID.randomUUID(), "PEN", new BigDecimal("99.8000"));
        String key = command.getOrderId().toString();

        // 3 copias del MISMO mensaje (mismo commandId).
        orchestrator.send(key, command);
        orchestrator.send(key, command);
        orchestrator.send(key, command);
        waitBehindSentinel(key);

        assertEquals(1, paymentsFor(command.getOrderId()), "🎟️ the torn ticket: the Inbox ignores the 2 copies");
        assertEquals(1, inboxEntriesFor(command.getCommandId()));
        assertEquals(1, outboxNotesFor(command.getOrderId()), "the stamp exists -> the answer already exists: no repeat");
    }

    @Test
    void aSecondCommandForTheSameOrder_isNotChargedAgain_butTheAnswerIsRepeated() {
        UUID orderId = UUID.randomUUID();
        ChargePayment first = aChargePayment(orderId, "PEN", new BigDecimal("99.8000"));
        ChargePayment second = aChargePayment(orderId, "PEN", new BigDecimal("99.8000"));   // OTRO commandId
        String key = orderId.toString();

        orchestrator.send(key, first);
        orchestrator.send(key, second);

        waitUntil(() -> paymentEvents.completedFor(orderId).size() == 2);
        List<ConsumerRecord<String, PaymentCompleted>> answers = paymentEvents.completedFor(orderId);
        assertEquals(1, paymentsFor(orderId), "💺 the occupied seat: the customer is charged ONCE");
        assertEquals(answers.get(0).value().getPaymentId(), answers.get(1).value().getPaymentId(),
                "both answers talk about the SAME payment");
        assertNotEquals(answers.get(0).value().getEventId(), answers.get(1).value().getEventId(),
                "...but each answer is a NEW event (new eventId)");
        assertEquals(1, inboxEntriesFor(first.getCommandId()));
        assertEquals(1, inboxEntriesFor(second.getCommandId()));
    }

    @Test
    void overTheLimit_isDeclined_andAnsweredWithPaymentFailed_notWithTheDlq() {
        ChargePayment tooExpensive = aChargePayment(UUID.randomUUID(), "PEN", new BigDecimal("6000.0000"));
        String key = tooExpensive.getOrderId().toString();

        orchestrator.send(key, tooExpensive);

        waitUntil(() -> !paymentEvents.failedFor(tooExpensive.getOrderId()).isEmpty());
        PaymentEntity payment = paymentOf(tooExpensive.getOrderId());
        assertEquals(PaymentStatus.FAILED, payment.getStatus(), "a decline is saved, not thrown away");
        assertEquals(DeclineReason.AMOUNT_LIMIT_EXCEEDED, payment.getDeclineReason());
        assertEquals(PaymentFailureReason.AMOUNT_LIMIT_EXCEEDED,
                paymentEvents.failedFor(tooExpensive.getOrderId()).get(0).value().getReason());
        assertTrue(dlq.findByKey(key).isEmpty(), "a business 'no' is NOT a poison message");
    }

    @Test
    void aDeclinedOrderAskedAgain_staysDeclined_andRepeatsPaymentFailed() {
        UUID orderId = UUID.randomUUID();
        String key = orderId.toString();

        orchestrator.send(key, aChargePayment(orderId, "PEN", new BigDecimal("6000.0000")));
        orchestrator.send(key, aChargePayment(orderId, "PEN", new BigDecimal("6000.0000")));

        waitUntil(() -> paymentEvents.failedFor(orderId).size() == 2);
        assertEquals(1, paymentsFor(orderId));
        assertEquals(PaymentStatus.FAILED, paymentOf(orderId).getStatus(), "we don't retry a decline on our own");
        assertTrue(paymentEvents.completedFor(orderId).isEmpty());
    }

    @Test
    void anImpossibleCommand_goesToTheDlq_andTheConsumerKeepsWorking() {
        ChargePayment poison = aChargePayment(UUID.randomUUID(), "XYZ", new BigDecimal("99.8000"));   // moneda imposible
        String key = poison.getOrderId().toString();

        orchestrator.send(key, poison);
        waitBehindSentinel(key);   // si el centinela se cobra, el veneno NO bloqueó la partición

        assertEquals(0, paymentsFor(poison.getOrderId()), "the poison message must not be charged");
        assertEquals(0, inboxEntriesFor(poison.getCommandId()), "the rollback leaves nothing in the Inbox");

        waitUntil(() -> dlq.findByKey(key).isPresent());
        ConsumerRecord<String, SpecificRecord> deadLetter = dlq.findByKey(key).orElseThrow();
        assertInstanceOf(ChargePayment.class, deadLetter.value(), "the DLQ keeps the original command, in Avro");
        String reason = TestDlqReader.header(deadLetter, "dead-letter-reason");
        assertTrue(reason != null && reason.contains("unknown currency 'XYZ'"), "unexpected reason: " + reason);
    }

    @Test
    void aMessageThatIsNotACommand_goesToTheDlq() {
        UUID orderId = UUID.randomUUID();
        String key = orderId.toString();
        // Un EVENTO publicado por error en el topic de COMANDOS.
        PaymentFailed wrongTopic = PaymentFailed.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setOrderId(orderId)
                .setReason(PaymentFailureReason.UNKNOWN)
                .setDetail("published on the wrong topic")
                .build();

        orchestrator.send(key, wrongTopic);

        waitUntil(() -> dlq.findByKey(key).isPresent());
        ConsumerRecord<String, SpecificRecord> deadLetter = dlq.findByKey(key).orElseThrow();
        assertEquals(UnsupportedCommandException.class.getName(),
                TestDlqReader.header(deadLetter, "dead-letter-exception-class-name"));
        assertEquals(0, paymentsFor(orderId));
    }

    // ----------------------------------------------------------------- ayudantes

    /**
     * Un "centinela" (🧹 el coche escoba): OTRO pedido enviado con la MISMA key -> misma partición ->
     * se procesa DESPUÉS de los mensajes anteriores. Cuando el centinela está cobrado, los anteriores ya se procesaron.
     */
    private void waitBehindSentinel(String key) {
        ChargePayment sentinel = aChargePayment(UUID.randomUUID(), "PEN", new BigDecimal("10.0000"));
        orchestrator.send(key, sentinel);
        waitUntil(() -> paymentsFor(sentinel.getOrderId()) == 1);
    }

    private PaymentEntity paymentOf(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> payments.find("orderId", orderId).<PaymentEntity>firstResult());
    }

    private long paymentsFor(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> payments.count("orderId", orderId));
    }

    private long inboxEntriesFor(UUID commandId) {
        return QuarkusTransaction.requiringNew().call(() -> inbox.count("commandId", commandId));
    }

    private long outboxNotesFor(UUID orderId) {
        return QuarkusTransaction.requiringNew().call(() -> outbox.count("messageKey", orderId.toString()));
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

    private static ChargePayment aChargePayment(UUID orderId, String currency, BigDecimal amount) {
        return ChargePayment.newBuilder()
                .setCommandId(UUID.randomUUID())
                .setIssuedAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setOrderId(orderId)
                .setCustomerId(UUID.randomUUID())
                .setAmount(amount)
                .setCurrency(currency)
                .build();
    }
}
