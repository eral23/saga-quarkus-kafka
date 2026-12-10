package com.acme.ecommerce.notification.infrastructure.mail;

import com.acme.ecommerce.notification.infrastructure.messaging.kafka.TestPaymentRefundedProducer;
import com.acme.ecommerce.notification.infrastructure.persistence.panache.SentNotificationEntityRepository;
import com.acme.ecommerce.payment.events.PaymentRefunded;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prueba el envío real por SMTP desde el consumidor de Kafka.
 * Cubre el interbloqueo descrito en {@code QuarkusMailerEmailSender}, que no se reproduce con un correo simulado.
 */
@QuarkusTest
@WithTestResource(MailpitTestResource.class)
class RealSmtpRefundEmailTest {

    @Inject
    TestPaymentRefundedProducer pagos;

    @Inject
    SentNotificationEntityRepository sentTray;

    @Test
    void aRefundEmail_reallyLeavesBySmtp_andArrivesAtTheMailServer() {
        // Se lee aquí porque @ConfigProperty se validaría también en las pruebas que no usan Mailpit.
        String mailpitApi = ConfigProvider.getConfig().getValue("test.mailpit.api", String.class);
        PaymentRefunded refund = aPaymentRefunded();

        pagos.send(refund);

        // El registro se guarda después de enviar el correo.
        waitUntil(() -> rowsFor(refund) == 1);
        String inbox = get(mailpitApi + "/messages");
        assertTrue(inbox.contains("cliente-" + refund.getCustomerId() + "@example.com"),
                "the email must have arrived at Mailpit: " + inbox);
        assertTrue(inbox.contains("\"Subject\":\"Te hemos devuelto 99.80 PEN\""),
                "unexpected subject: " + inbox);
    }

    // ---------------- Métodos auxiliares ----------------

    private long rowsFor(PaymentRefunded refund) {
        return QuarkusTransaction.requiringNew().call(() -> sentTray.count("paymentId", refund.getPaymentId()));
    }

    private static String get(String url) {
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofString()).body();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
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

    private static PaymentRefunded aPaymentRefunded() {
        return PaymentRefunded.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .setPaymentId(UUID.randomUUID())
                .setOrderId(UUID.randomUUID())
                .setCustomerId(UUID.randomUUID())
                .setAmount(new BigDecimal("99.8000"))
                .setCurrency("PEN")
                .build();
    }
}
