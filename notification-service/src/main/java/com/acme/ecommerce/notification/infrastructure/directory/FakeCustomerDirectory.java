package com.acme.ecommerce.notification.infrastructure.directory;

import com.acme.ecommerce.notification.domain.port.CustomerDirectory;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador FALSO del directorio de clientes: inventa la dirección a partir del customerId.
 * example.com es un dominio RESERVADO (RFC 2606): ningún correo a esa dirección llega a una persona real.
 *
 * En la vida real aquí habría un Customer Service: una llamada REST, o una copia local de sus eventos
 * (CustomerRegistered, EmailChanged...). Solo cambiaría ESTA clase: el resto habla con el puerto.
 *
 * <p>{@code notification.directory.send-all-to} (bloque 7e-7, SOLO para el laboratorio): si tiene valor, TODOS los
 * correos van a esa única dirección, sea quien sea el cliente. Normalmente no existe.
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
