package com.acme.ecommerce.inventory.infrastructure.messaging;

/** Nombres de los tipos de comando, tal como se apuntan en processed_commands.command_type. */
public final class CommandTypes {

    public static final String RESERVE_STOCK = "ReserveStock";
    public static final String RELEASE_STOCK = "ReleaseStock";

    private CommandTypes() {
    }
}
