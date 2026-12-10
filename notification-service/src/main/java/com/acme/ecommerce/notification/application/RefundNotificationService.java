package com.acme.ecommerce.notification.application;

import com.acme.ecommerce.notification.domain.model.Email;
import com.acme.ecommerce.notification.domain.model.RefundEmail;
import com.acme.ecommerce.notification.domain.model.RefundedPayment;
import com.acme.ecommerce.notification.domain.model.SentNotification;
import com.acme.ecommerce.notification.domain.port.CustomerDirectory;
import com.acme.ecommerce.notification.domain.port.EmailSender;
import com.acme.ecommerce.notification.domain.port.SentNotificationRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.time.Clock;

/**
 * La SECRETARIA de Notificaciones: con cada "Pagos devolvió el dinero", avisa al cliente UNA vez.
 * Su ruta: ¿ya le escribí por este cobro? -> ¿a qué correo? -> redactar -> ENVIAR -> APUNTAR.
 *
 * Está en una clase APARTE del consumidor (que tiene @Retry): así cada reintento abre una transacción NUEVA
 * (las muñecas rusas: Retry por fuera, Transactional por dentro).
 */
@ApplicationScoped
public class RefundNotificationService {

    private static final Logger LOG = Logger.getLogger(RefundNotificationService.class);

    private final SentNotificationRepository sentTray;
    private final CustomerDirectory directory;
    private final EmailSender sender;
    private final Clock clock;
    private final String subjectTemplate;

    public RefundNotificationService(SentNotificationRepository sentTray, CustomerDirectory directory,
                                     EmailSender sender, Clock clock,
                                     @ConfigProperty(name = "notification.refund-email.subject") String subjectTemplate) {
        this.sentTray = sentTray;
        this.directory = directory;
        this.sender = sender;
        this.clock = clock;
        this.subjectTemplate = subjectTemplate;
    }

    @Transactional
    public void notifyRefund(RefundedPayment refund) {
        // ① ¿Ya le escribí por ESTE cobro? Se pregunta por el paymentId (la butaca), no por el eventId (la entrada):
        //    Pagos contesta con un eventId NUEVO cada vez que repite su respuesta (p. ej. a un reenvío del sereno).
        //    La butaca para también el MISMO evento repetido: mismo evento = mismo paymentId.
        if (sentTray.alreadySentFor(refund.paymentId())) {
            LOG.infof("Refund email already sent for paymentId=%s orderId=%s: eventId=%s ignored",
                    refund.paymentId(), refund.orderId(), refund.eventId());
            return;
        }

        // ② ¿A qué correo? ③ Redactar (si un dato es imposible -> InvalidNotificationException -> DLQ).
        String recipient = directory.emailOf(refund.customerId());
        Email email = RefundEmail.compose(refund, recipient, subjectTemplate);

        // ④ ENVIAR primero... ⑤ ...y APUNTAR después (el INSERT llega a la base de datos con el COMMIT).
        //    Si el servicio se cae entre ④ y ⑤, Kafka vuelve a entregar el evento y el cliente recibe un correo
        //    repetido. Al revés (apuntar -> enviar) el riesgo sería un cliente SIN correo: "mejor dos que ninguno".
        sender.send(email);
        sentTray.record(new SentNotification(refund.eventId(), refund.orderId(), refund.paymentId(),
                recipient, email.subject(), clock.instant()));

        LOG.infof("Refund email sent to %s for orderId=%s paymentId=%s", recipient, refund.orderId(), refund.paymentId());
    }
}
