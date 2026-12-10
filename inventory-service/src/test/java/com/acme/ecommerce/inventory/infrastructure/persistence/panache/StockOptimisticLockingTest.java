package com.acme.ecommerce.inventory.infrastructure.persistence.panache;

import com.acme.ecommerce.inventory.domain.model.StockItem;
import com.acme.ecommerce.inventory.domain.port.StockRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class StockOptimisticLockingTest {

    @Inject
    StockRepository stock;

    @Inject
    StockItemEntityRepository entities;

    @Test
    void twoOrdersRacingForTheLastUnit_theSecondCommitFails_insteadOfSellingItTwice() {
        String product = "TEST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        QuarkusTransaction.requiringNew().run(() -> entities.persist(new StockItemEntity(product, 1)));

        RuntimeException failure = assertThrows(RuntimeException.class, () ->
                QuarkusTransaction.requiringNew().run(() -> {
                    // Pedido A lee el estante: queda 1 unidad (versión 0).
                    StockItem mine = stock.findByProductIds(List.of(product)).get(product);

                    // Mientras tanto, el pedido B (otro hilo, otra partición) se lleva esa unidad y hace COMMIT.
                    QuarkusTransaction.requiringNew().run(() -> {
                        StockItem theirs = stock.findByProductIds(List.of(product)).get(product);
                        stock.save(theirs.take(1));
                    });

                    // A sigue viendo 1 unidad, así que el dominio le deja cogerla...
                    stock.save(mine.take(1));
                    // ...pero al hacer COMMIT: UPDATE ... WHERE product_id = ? AND version = 0 -> 0 filas -> excepción.
                }));

        assertTrue(causedBy(failure, OptimisticLockException.class), "expected an optimistic lock failure, got: " + failure);
        assertEquals(0, QuarkusTransaction.requiringNew().call(() -> entities.findById(product).getAvailable()),
                "the unit was sold ONCE (to B), not twice");
        assertEquals(1, QuarkusTransaction.requiringNew().call(() -> entities.findById(product).getVersion()));
    }

    private static boolean causedBy(Throwable error, Class<? extends Throwable> type) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}
