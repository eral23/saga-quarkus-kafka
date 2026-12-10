package com.acme.ecommerce.notification.domain.port;

import com.acme.ecommerce.notification.domain.model.Email;

/** Puerto de salida para el envío de correos. */
public interface EmailSender {

    void send(Email email);
}
