package com.acme.ecommerce.inventory.domain.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StockItemTest {

    @Test
    void take_returnsANewItem_andTheOriginalDoesNotChange() {
        StockItem shelf = new StockItem("SKU-1001", 10);

        StockItem afterTaking = shelf.take(3);

        assertEquals(7, afterTaking.getAvailable());
        assertEquals(10, shelf.getAvailable(), "immutable: the original is a photocopy that never changes");
    }

    @Test
    void takingMoreThanAvailable_isRefused() {
        StockItem shelf = new StockItem("SKU-1001", 2);

        assertThrows(IllegalStateException.class, () -> shelf.take(3));
    }

    @Test
    void giveBack_putsTheUnitsBackOnTheShelf() {
        assertEquals(5, new StockItem("SKU-1001", 2).giveBack(3).getAvailable());
    }
}
