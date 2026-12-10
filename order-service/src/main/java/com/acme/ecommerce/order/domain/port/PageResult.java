package com.acme.ecommerce.order.domain.port;

import java.util.List;

/**
 * Resultado paginado agnóstico de framework.
 */
public record PageResult<T>(List<T> content, int page, int size, long totalElements) {

    public PageResult {
        content = List.copyOf(content);
    }

    public int totalPages() {
        return (int) ((totalElements + size - 1) / size);
    }
}
