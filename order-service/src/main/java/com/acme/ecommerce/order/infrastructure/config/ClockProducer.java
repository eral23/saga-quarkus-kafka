package com.acme.ecommerce.order.infrastructure.config;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

/**
 * Expone un Clock como bean CDI para que el tiempo sea inyectable (y simulable en tests).
 * OJO: es jakarta.enterprise.inject.Produces (CDI), NO jakarta.ws.rs.Produces (JAX-RS).
 */
@ApplicationScoped
public class ClockProducer {

    /**
     * Reloj UTC que avanza de microsegundo en microsegundo: PostgreSQL guarda timestamps con
     * 6 decimales, así que lo que devolvemos al crear es exactamente lo que se lee después.
     */
    @Produces
    @Singleton
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }
}
