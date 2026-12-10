package com.acme.ecommerce.payment.infrastructure.messaging.kafka;

import com.acme.ecommerce.payment.commands.ChargePayment;
import com.acme.ecommerce.payment.commands.RefundPayment;
import com.acme.ecommerce.payment.domain.exception.IllegalRefundException;
import com.acme.ecommerce.payment.domain.model.PaymentStatus;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import com.acme.ecommerce.payment.infrastructure.messaging.inbox.ProcessedCommandRepository;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bloque 7d: Pagos aprende a DEVOLVER. Con Kafka de verdad: el test hace de orquestador ("cobra" y luego
 * "reembolsa") y lee lo que Pagos anuncia. Las tres respuestas de siempre:
 * devolver (COMPLETED), repetir la respuesta (ya REFUNDED) o contradicción -> DLQ (nunca se cobró).
 */
@QuarkusTest
class RefundPaymentFlowTest {

    @Inject
    TestPaymentCommandsProducer orchestrator;

    @Inject
    TestPaymentEventsReader paymentEvents;

    @Inject
    TestDlqReader dlq;

    @Inject
    PaymentEntityRepository payments;

    @Inject
    ProcessedCommandRepository inbox;

    @Test
    void aRefundForAChargedOrder_givesTheMoneyBack_andIsAnsweredWithPaymentRefunded() {
        ChargePayment charge = aChargePayment(UUID.randomUUID(), new BigDecimal("99.8000"));
        UUID orderId = charge.getOrderId();
        UUID paymentId = chargeAndWait(charge);

        RefundPayment refund = aRefundPayment(orderId, paymentId);
        orchestrator.send(orderId.toString(), refund);

        waitUntil(() -> paymentEvents.refundedFor(orderId).size() == 1);
        ConsumerRecord<String, PaymentRefunded> answer = paymentEvents.refundedFor(orderId).get(0);
        PaymentEntity payment = paymentOf(orderId);

        assertEquals(PaymentStatus.REFUNDED, payment.getStatus(), "the money is back in the customer's account");
        assertNotNull(payment.getRefundedAt(), "REFUNDED <=> refunded_at (V5)");
        assertEquals(orderId.toString(), answer.key(), "key = orderId");
        assertEquals(paymentId, answer.value().getPaymentId());
        assertEquals(charge.getCustomerId(), answer.value().getCustomerId(), "for the email (notification-service)");
        assertEquals(0, charge.getAmount().compareTo(answer.value().getAmount()), "whoever charged knows how much");
        assertEquals(1, inboxEntriesFor(refund.getCommandId()));
    }

    @Test
    void aSecondRefund_doesNotGiveTheMoneyBackTwice_butRepeatsTheAnswer() {
        ChargePayment charge = aChargePayment(UUID.randomUUID(), new BigDecimal("99.8000"));
        UUID orderId = charge.getOrderId();
        UUID paymentId = chargeAndWait(charge);

        // Dos "reembolsa" DISTINTOS (otro commandId), como si llegaran 2 "cobrado" tardíos al orquestador.
        orchestrator.send(orderId.toString(), aRefundPayment(orderId, paymentId));
        orchestrator.send(orderId.toString(), aRefundPayment(orderId, paymentId));

        waitUntil(() -> paymentEvents.refundedFor(orderId).size() == 2);
        List<ConsumerRecord<String, PaymentRefunded>> answers = paymentEvents.refundedFor(orderId);
        assertEquals(answers.get(0).value().getOccurredAt(), answers.get(1).value().getOccurredAt(),
                "both answers talk about the SAME (first) refund");
        assertNotEquals(answers.get(0).value().getEventId(), answers.get(1).value().getEventId(),
                "...but each answer is a NEW event");
        assertEquals(1, paymentsFor(orderId), "still one receipt per order");
        assertEquals(PaymentStatus.REFUNDED, paymentOf(orderId).getStatus());
    }

    @Test
    void aChargeRepeatedAfterTheRefund_isAnsweredWithTheTruth_PaymentRefunded() {
        // La trampa de announce(): con el if/else de antes, un recibo REFUNDED se anunciaba como PaymentFailed.
        ChargePayment charge = aChargePayment(UUID.randomUUID(), new BigDecimal("99.8000"));
        UUID orderId = charge.getOrderId();
        UUID paymentId = chargeAndWait(charge);
        orchestrator.send(orderId.toString(), aRefundPayment(orderId, paymentId));
        waitUntil(() -> paymentEvents.refundedFor(orderId).size() == 1);

        orchestrator.send(orderId.toString(), aChargePayment(orderId, new BigDecimal("99.8000")));   // otro "cobra"

        waitUntil(() -> paymentEvents.refundedFor(orderId).size() == 2);
        assertTrue(paymentEvents.failedFor(orderId).isEmpty(), "a refunded payment never lies as 'failed'");
        assertEquals(1, paymentEvents.completedFor(orderId).size(), "and it is not charged again");
    }

    @Test
    void aRefundForADeclinedPayment_isAContradiction_andGoesToTheDlq() {
        ChargePayment tooExpensive = aChargePayment(UUID.randomUUID(), new BigDecimal("6000.0000"));
        UUID orderId = tooExpensive.getOrderId();
        orchestrator.send(orderId.toString(), tooExpensive);
        waitUntil(() -> !paymentEvents.failedFor(orderId).isEmpty());
        UUID declinedPaymentId = paymentOf(orderId).getId();

        orchestrator.send(orderId.toString(), aRefundPayment(orderId, declinedPaymentId));

        waitUntil(() -> dlq.findByKey(orderId.toString()).isPresent());
        ConsumerRecord<String, SpecificRecord> deadLetter = dlq.findByKey(orderId.toString()).orElseThrow();
        assertInstanceOf(RefundPayment.class, deadLetter.value(), "the DLQ keeps the original command");
        assertEquals(IllegalRefundException.class.getName(),
                TestDlqReader.header(deadLetter, "dead-letter-exception-class-name"));
        String reason = TestDlqReader.header(deadLetter, "dead-letter-reason");
        assertTrue(reason != null && reason.contains("was never charged (FAILED)"), "unexpected reason: " + reason);
        assertEquals(PaymentStatus.FAILED, paymentOf(orderId).getStatus(), "nothing changed");
        assertTrue(paymentEvents.refundedFor(orderId).isEmpty());
    }

    @Test
    void aRefundForAnOrderThatWasNeverCharged_goesToTheDlq() {
        UUID orderId = UUID.randomUUID();

        orchestrator.send(orderId.toString(), aRefundPayment(orderId, UUID.randomUUID()));

        waitUntil(() -> dlq.findByKey(orderId.toString()).isPresent());
        String reason = TestDlqReader.header(dlq.findByKey(orderId.toString()).orElseThrow(), "dead-letter-reason");
        assertTrue(reason != null && reason.contains("there is nothing to refund"), "unexpected reason: " + reason);
        assertEquals(0, paymentsFor(orderId));
    }

    // ----------------------------------------------------------------- ayudantes

    /** Envía el "cobra", espera el "cobrado" y devuelve el paymentId que anunció Pagos. */
    private UUID chargeAndWait(ChargePayment charge) {
        orchestrator.send(charge.getOrderId().toString(), charge);
        waitUntil(() -> !paymentEvents.completedFor(charge.getOrderId()).isEmpty());
        return paymentEvents.completedFor(charge.getOrderId()).get(0).value().getPaymentId();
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

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static ChargePayment aChargePayment(UUID orderId, BigDecimal amount) {
        return ChargePayment.newBuilder()
                .setCommandId(UUID.randomUUID())
                .setIssuedAt(now())
                .setOrderId(orderId)
                .setCustomerId(UUID.randomUUID())
                .setAmount(amount)
                .setCurrency("PEN")
                .build();
    }

    private static RefundPayment aRefundPayment(UUID orderId, UUID paymentId) {
        return RefundPayment.newBuilder()
                .setCommandId(UUID.randomUUID())
                .setIssuedAt(now())
                .setOrderId(orderId)
                .setPaymentId(paymentId)
                .setReason("late PaymentCompleted after timeout: payment")
                .build();
    }
}
