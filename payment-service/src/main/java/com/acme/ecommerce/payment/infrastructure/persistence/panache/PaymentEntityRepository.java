package com.acme.ecommerce.payment.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** Repositorio Panache de {@link PaymentEntity}. */
@ApplicationScoped
public class PaymentEntityRepository implements PanacheRepositoryBase<PaymentEntity, UUID> {
}
