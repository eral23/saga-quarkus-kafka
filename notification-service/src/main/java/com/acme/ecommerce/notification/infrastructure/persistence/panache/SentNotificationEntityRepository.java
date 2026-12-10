package com.acme.ecommerce.notification.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** Repositorio Panache de {@link SentNotificationEntity}. */
@ApplicationScoped
public class SentNotificationEntityRepository implements PanacheRepositoryBase<SentNotificationEntity, UUID> {
}
