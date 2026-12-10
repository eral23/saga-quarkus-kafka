package com.acme.ecommerce.notification.domain.model;

import java.util.Objects;

/**
 * Un correo ya redactado: a quién, el asunto y el texto. Inmutable.
 * No sabe NADA de cómo se envía (eso es el puerto EmailSender).
 */
public record Email(String to, String subject, String text) {

    public Email {
        requireText(to, "to");
        requireText(subject, "subject");
        requireText(text, "text");
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
