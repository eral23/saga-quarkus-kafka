package com.acme.ecommerce.notification.domain.model;

import java.util.Objects;

/** Correo listo para enviar. */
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
