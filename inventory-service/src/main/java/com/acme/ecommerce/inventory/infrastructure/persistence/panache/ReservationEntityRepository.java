package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** El "almacenero" de Panache: sabe guardar y buscar ReservationEntity. */
@ApplicationScoped
public class ReservationEntityRepository implements PanacheRepositoryBase<ReservationEntity, UUID> {
}
