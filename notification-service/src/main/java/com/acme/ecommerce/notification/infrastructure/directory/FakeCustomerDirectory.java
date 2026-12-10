package com.acme.ecommerce.notification.infrastructure.directory;

import com.acme.ecommerce.notification.domain.port.CustomerDirectory;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Directorio de clientes simulado: genera una dirección de example.com (RFC 2606) a partir del customerId.
 * <p>
 * La propiedad {@code notification.directory.send-all-to} permite redirigir todos los correos a una dirección.
 */
@ApplicationScoped
public class FakeCustomerDirectory implements CustomerDirectory {

    private final Optional<String> sendAllTo;

    public FakeCustomerDirectory(@ConfigProperty(name = "notification.directory.send-all-to") Optional<String> sendAllTo) {
        this.sendAllTo = sendAllTo;
    }

    @Override
    public String emailOf(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId must not be null");
        return sendAllTo.orElseGet(() -> "cliente-" + customerId + "@example.com");
    }
}
