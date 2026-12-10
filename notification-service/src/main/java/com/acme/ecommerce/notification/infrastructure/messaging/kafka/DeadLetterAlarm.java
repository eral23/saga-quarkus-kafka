package com.acme.ecommerce.notification.infrastructure.messaging.kafka;

import com.acme.ecommerce.notification.domain.model.Email;
import com.acme.ecommerce.notification.domain.port.EmailSender;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;

/**
 * Envía una alerta por correo cuando llega un mensaje a cualquier DLQ.
 * Solo lee las cabeceras, por lo que no necesita deserializar el contenido.
 */
@ApplicationScoped
public class DeadLetterAlarm {

    private static final Logger LOG = Logger.getLogger(DeadLetterAlarm.class);

    private final EmailSender sender;
    private final String team;

    public DeadLetterAlarm(EmailSender sender, @ConfigProperty(name = "notification.dlq-alarm.team") String team) {
        this.sender = sender;
        this.team = team;
    }

    @Incoming("dead-letters-in")
    @Blocking
    public void onDeadLetter(ConsumerRecord<byte[], byte[]> record) {
        String dlq = record.topic();
        String reason = header(record, "dead-letter-reason");
        String key = text(record.key());

        LOG.errorf("A message fell into %s: key=%s reason=%s", dlq, key, reason);

        sender.send(new Email(team, "Mensaje en "+ dlq, "Motivo: "+ reason));

    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? "(sin motivo)" : text(header.value());
    }

    private static String text(byte[] bytes) {
        return bytes == null ? "(vacío)" : new String(bytes, StandardCharsets.UTF_8);
    }
}
