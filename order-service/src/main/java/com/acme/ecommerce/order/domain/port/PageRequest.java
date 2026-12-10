package com.acme.ecommerce.order.domain.port;

/**
 * Petición de paginación agnóstica de framework (ni JAX-RS ni Panache).
 */
public record PageRequest(int page, int size) {

    public PageRequest {
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be >= 1");
        }
    }

    public long offset() {
        return (long) page * size;
    }
}
