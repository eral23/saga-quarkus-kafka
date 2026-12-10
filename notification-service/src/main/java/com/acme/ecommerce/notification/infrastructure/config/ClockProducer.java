package com.acme.ecommerce.notification.infrastructure.config;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

/** Expone un Clock como bean CDI, lo que permite sustituirlo en las pruebas. */
@ApplicationScoped
public class ClockProducer {

    /** Precisión de microsegundos, igual que los timestamps de PostgreSQL. */
    @Produces
    @Singleton
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }
}
