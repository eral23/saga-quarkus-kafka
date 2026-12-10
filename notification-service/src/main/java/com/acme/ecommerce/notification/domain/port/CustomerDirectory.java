package com.acme.ecommerce.notification.domain.port;

import java.util.UUID;

/** Puerto de salida para obtener el correo de un cliente. */
public interface CustomerDirectory {

    String emailOf(UUID customerId);
}
