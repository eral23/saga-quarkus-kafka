package com.acme.ecommerce.notification.infrastructure.mail;

import com.acme.ecommerce.notification.domain.model.Email;
import com.acme.ecommerce.notification.domain.port.EmailSender;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.Mailer;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Envía los correos con Quarkus Mailer desde un hilo propio (patrón bulkhead).
 * <p>
 * El consumidor de Kafka procesa cada mensaje como una tarea ordenada en su contexto de Vert.x, y el cliente SMTP
 * necesita ejecutar otra tarea en ese mismo contexto antes de conectar, lo que provoca un interbloqueo. El hilo
 * propio lo evita; el caso está cubierto por {@code RealSmtpRefundEmailTest}.
 */
@ApplicationScoped
public class QuarkusMailerEmailSender implements EmailSender {

    private final Mailer mailer;
    private final Duration sendTimeout;
    /** Un único hilo es suficiente: los mensajes se procesan de uno en uno. */
    private final ExecutorService postman = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "notification-postman");
        thread.setDaemon(true);
        return thread;
    });

    public QuarkusMailerEmailSender(Mailer mailer,
                                    @ConfigProperty(name = "notification.mail.send-timeout") Duration sendTimeout) {
        this.mailer = mailer;
        this.sendTimeout = sendTimeout;
    }

    @Override
    public void send(Email email) {
        Future<?> delivery = postman.submit(() -> mailer.send(Mail.withText(email.to(), email.subject(), email.text())));
        try {
            delivery.get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            delivery.cancel(true);   // interrumpe el envío pendiente
            throw new IllegalStateException("The email to " + email.to() + " did not leave within " + sendTimeout, e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The email to " + email.to() + " could not be sent: " + e.getCause().getMessage(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending the email to " + email.to(), e);
        }
    }

    /** Detiene el hilo de envío al apagar el servicio. */
    @PreDestroy
    void stopPostman() {
        postman.shutdownNow();
    }
}
