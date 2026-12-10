package com.acme.ecommerce.notification.infrastructure.directory;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Test puro (sin Quarkus): el directorio falso y su "todos a esta dirección" del laboratorio (bloque 7e-7). */
class FakeCustomerDirectoryTest {

    private final UUID customerId = UUID.randomUUID();

    @Test
    void normally_everyCustomerGetsAnInventedAddress_thatReachesNobody() {
        FakeCustomerDirectory directory = new FakeCustomerDirectory(Optional.empty());

        assertEquals("cliente-" + customerId + "@example.com", directory.emailOf(customerId));
    }

    @Test
    void withSendAllTo_everyEmailGoesToThatAddress_whoeverTheCustomerIs() {
        FakeCustomerDirectory directory = new FakeCustomerDirectory(Optional.of("solo-a-mi@example.com"));

        assertEquals("solo-a-mi@example.com", directory.emailOf(customerId));
        assertEquals("solo-a-mi@example.com", directory.emailOf(UUID.randomUUID()));
    }
}
