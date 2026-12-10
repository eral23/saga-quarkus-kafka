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
 * Adaptador del buzón: entrega el correo a Quarkus Mailer.
 * Mailer (no ReactiveMailer) = la versión IMPERATIVA: el hilo espera hasta que el correo sale (o falla).
 * El remitente sale de quarkus.mailer.from. En dev y en los tests el Mailer está simulado (quarkus.mailer.mock=true);
 * en el laboratorio (bloque 7e) entrega de verdad, por SMTP, a Mailpit.
 *
 * <p><b>¿Por qué el cartero sale por SU PROPIA PUERTA (un hilo propio)?</b> Lo descubrió el laboratorio (7e-5).
 * Este adaptador se llama desde la puerta de Kafka, un {@code @Blocking} ORDENADO: el mensaje se procesa como una
 * tarea en la "fila única" de su contexto de Vert.x. El cliente SMTP de Vert.x (vertx-mail-client 4.5.x), antes de
 * conectar, pide OTRA tarea ordenada en ESA MISMA fila ({@code Vertx.executeBlocking}). Esa tarea espera a que
 * termine el mensaje... y el mensaje espera al correo: INTERBLOQUEO. El correo no salía nunca; a los 60 s
 * (quarkus.mailer.timeout) fallaba, @Retry lo repetía, el aviso acababa en la DLQ, y al soltarse la fila salían
 * de golpe los envíos atascados (correos repetidos). El cartero simulado no hace esa tarea: por eso ni dev ni los
 * tests con MockMailbox lo veían; lo vigila {@code RealSmtpRefundEmailTest}.
 *
 * <p>La solución (patrón "bulkhead", mamparo): enviar desde un hilo PROPIO, sin contexto de Vert.x, y ESPERAR aquí
 * a que termine. El orden del servicio no cambia: preguntar -> ENVIAR (y esperar) -> apuntar. NO quites este hilo
 * para "simplificar": volvería el interbloqueo.
 */
@ApplicationScoped
public class QuarkusMailerEmailSender implements EmailSender {

    private final Mailer mailer;
    private final Duration sendTimeout;
    /** El hilo propio del cartero: uno basta, porque la puerta de Kafka procesa los mensajes de uno en uno. */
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
            delivery.cancel(true);   // despierta al cartero: que no se quede esperando para siempre
            throw new IllegalStateException("The email to " + email.to() + " did not leave within " + sendTimeout, e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The email to " + email.to() + " could not be sent: " + e.getCause().getMessage(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending the email to " + email.to(), e);
        }
    }

    /** Al apagar el servicio, el hilo del cartero se apaga también. */
    @PreDestroy
    void stopPostman() {
        postman.shutdownNow();
    }
}
