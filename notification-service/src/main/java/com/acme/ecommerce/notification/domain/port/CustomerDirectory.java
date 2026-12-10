package com.acme.ecommerce.notification.domain.port;

import java.util.UUID;

/**
 * Puerto de SALIDA: el directorio de clientes ("¿a qué correo le escribo a este cliente?").
 * Hoy lo cumple un directorio FALSO (FakeCustomerDirectory). En la vida real sería un Customer Service.
 */
public interface CustomerDirectory {

    String emailOf(UUID customerId);
}
