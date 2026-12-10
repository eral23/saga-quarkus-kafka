package com.acme.ecommerce.payment.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/** El "almacenero" de Panache: sabe guardar y buscar PaymentEntity. */
@ApplicationScoped
public class PaymentEntityRepository implements PanacheRepositoryBase<PaymentEntity, UUID> {
}
