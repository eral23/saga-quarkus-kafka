package com.acme.ecommerce.order.infrastructure.persistence.panache;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/**
 * Repositorio Panache: habla en ENTIDADES ({@link OrderEntity}) y trae ya hechos
 * persist, findById, findByIdOptional, findAll, find, count, page...
 * <p>
 * Solo lo usa {@link PanacheOrderRepository}. El resto de la aplicación
 * no lo conoce: solo conoce el puerto {@code OrderRepository}.
 * <p>
 * PanacheRepositoryBase&lt;Entidad, TipoDelId&gt;: el id es UUID porque lo asigna el dominio.
 */
@ApplicationScoped
public class OrderEntityRepository implements PanacheRepositoryBase<OrderEntity, UUID> {
}
