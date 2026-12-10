package com.acme.ecommerce.notification.domain.port;

import com.acme.ecommerce.notification.domain.model.Email;

/**
 * Puerto de SALIDA: el buzón de correos. Hoy lo cumple Quarkus Mailer (QuarkusMailerEmailSender), en modo simulado.
 * Si un día cambiamos de proveedor (SMTP, una API de correo...), solo cambia el adaptador.
 */
public interface EmailSender {

    void send(Email email);
}
