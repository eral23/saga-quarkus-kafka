package com.acme.ecommerce.payment.infrastructure.config;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

/**
 * Expone un Clock como bean CDI (inyectable y simulable en tests).
 * Sí, es igual que el de order-service: en microservicios, un poco de código repetido
 * es mejor que una librería compartida que ate a los dos servicios.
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
