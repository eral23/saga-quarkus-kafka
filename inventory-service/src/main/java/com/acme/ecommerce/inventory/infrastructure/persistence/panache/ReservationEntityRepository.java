package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** Repositorio Panache de {@link ReservationEntity}. */
@ApplicationScoped
public class ReservationEntityRepository implements PanacheRepositoryBase<ReservationEntity, UUID> {
}
