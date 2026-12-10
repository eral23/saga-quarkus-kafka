package com.acme.ecommerce.notification.infrastructure.config;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

/**
 * Expone un Clock como bean CDI (inyectable y simulable en tests).
 * Sí, es igual que el de los otros servicios: en microservicios, un poco de código repetido
 * es mejor que una librería compartida que ate a todos los servicios.
 */
@ApplicationScoped
public class ClockProducer {

    /** Reloj UTC en microsegundos: PostgreSQL guarda timestamps con 6 decimales. */
    @Produces
    @Singleton
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }
}
