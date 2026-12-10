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
 * Notifica al cliente el reembolso de un cobro, una sola vez por cobro.
 * Es independiente del consumidor para que cada reintento abra una transacción nueva.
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
        // Se comprueba por paymentId: un mismo reembolso puede llegar con distintos eventId.
        if (sentTray.alreadySentFor(refund.paymentId())) {
            LOG.infof("Refund email already sent for paymentId=%s orderId=%s: eventId=%s ignored",
                    refund.paymentId(), refund.orderId(), refund.eventId());
            return;
        }

        String recipient = directory.emailOf(refund.customerId());
        Email email = RefundEmail.compose(refund, recipient, subjectTemplate);

        // Se envía antes de registrar: ante un fallo es preferible un correo repetido a uno perdido.
        sender.send(email);
        sentTray.record(new SentNotification(refund.eventId(), refund.orderId(), refund.paymentId(),
                recipient, email.subject(), clock.instant()));

        LOG.infof("Refund email sent to %s for orderId=%s paymentId=%s", recipient, refund.orderId(), refund.paymentId());
    }
}
