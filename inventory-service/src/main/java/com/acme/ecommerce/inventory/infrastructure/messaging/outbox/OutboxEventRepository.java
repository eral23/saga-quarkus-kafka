package com.acme.ecommerce.inventory.infrastructure.messaging.outbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class OutboxEventRepository implements PanacheRepositoryBase<OutboxEventEntity, UUID> {

    /**
     * Obtiene y bloquea los mensajes pendientes más antiguos. SKIP LOCKED evita que varias instancias procesen los
     * mismos mensajes a la vez.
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
