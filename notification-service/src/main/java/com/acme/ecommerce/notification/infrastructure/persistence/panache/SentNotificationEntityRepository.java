package com.acme.ecommerce.notification.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** El "almacenero" de Panache para sent_notifications (vacío: Panache ya trae persist, count, find...). */
@ApplicationScoped
public class SentNotificationEntityRepository implements PanacheRepositoryBase<SentNotificationEntity, UUID> {
}
