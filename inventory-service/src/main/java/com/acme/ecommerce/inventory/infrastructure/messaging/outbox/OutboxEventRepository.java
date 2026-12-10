package com.acme.ecommerce.inventory.infrastructure.messaging.outbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class OutboxEventRepository implements PanacheRepositoryBase<OutboxEventEntity, UUID> {

    /**
     * Coge los eventos PENDIENTES más antiguos y los BLOQUEA hasta el final de la transacción.
     * - FOR UPDATE: nadie más puede tocar estas filas mientras las enviamos.
     * - SKIP LOCKED: si otra instancia del servicio ya bloqueó alguna, nos la saltamos
     *   (ni esperamos ni la enviamos dos veces).
     */
    @SuppressWarnings("unchecked")
    public List<OutboxEventEntity> lockNextPending(int limit) {
        return getEntityManager()
                .createNativeQuery("""
                        SELECT * FROM outbox_events
                        WHERE published_at IS NULL
                        ORDER BY created_at, id
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """, OutboxEventEntity.class)
                .setParameter("limit", limit)
                .getResultList();
    }
}
