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
 * Bloque 7e-5: el correo sale DE VERDAD, por SMTP, desde la puerta de Kafka.
 * Los demás tests usan el cartero SIMULADO (MockMailbox), que no pasa por el cliente SMTP de Vert.x: por eso no
 * podían ver el interbloqueo que encontró el laboratorio (ver QuarkusMailerEmailSender). Este test sí lo vería:
 * sin el hilo propio del cartero, la fila nunca aparece y el test falla por tiempo ("timed out waiting...").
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
        // Se lee AQUÍ y no con @ConfigProperty: Quarkus revisa los @ConfigProperty de TODAS las clases de test al
        // arrancar, y en los demás tests (sin Mailpit) esta propiedad no existe.
        String mailpitApi = ConfigProvider.getConfig().getValue("test.mailpit.api", String.class);
        PaymentRefunded refund = aPaymentRefunded();

        pagos.send(refund);

        // Lo ÚLTIMO que pasa: la fila. Se apunta DESPUÉS de que el correo salió (preguntar -> enviar -> apuntar).
        waitUntil(() -> rowsFor(refund) == 1);
        String inbox = get(mailpitApi + "/messages");
        assertTrue(inbox.contains("cliente-" + refund.getCustomerId() + "@example.com"),
                "the email must have arrived at Mailpit: " + inbox);
        assertTrue(inbox.contains("\"Subject\":\"Te hemos devuelto 99.80 PEN\""),
                "unexpected subject: " + inbox);
    }

    // ----------------------------------------------------------------- ayudantes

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
