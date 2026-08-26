package com.example.inventarymanagement.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StockLevelTest {

    @Test
    void recalculateAvailable_onHandMinusReserved() {
        StockLevel stock = new StockLevel();
        stock.setQuantityOnHand(100);
        stock.setQuantityReserved(30);
        stock.recalculateAvailable();
        assertThat(stock.getQuantityAvailable()).isEqualTo(70);
    }

    @Test
    void recalculateAvailable_negativeResultClampsToZero() {
        StockLevel stock = new StockLevel();
        stock.setQuantityOnHand(5);
        stock.setQuantityReserved(20);
        stock.recalculateAvailable();
        assertThat(stock.getQuantityAvailable()).isZero();
    }

    @Test
    void recalculateAvailable_zeroOnHand_givesZero() {
        StockLevel stock = new StockLevel();
        stock.setQuantityOnHand(0);
        stock.setQuantityReserved(0);
        stock.recalculateAvailable();
        assertThat(stock.getQuantityAvailable()).isZero();
    }

    @Test
    void getQuantityAvailable_reflectsSetValue() {
        StockLevel stock = new StockLevel();
        stock.setQuantityOnHand(50);
        stock.setQuantityReserved(10);
        assertThat(stock.getQuantityAvailable()).isEqualTo(40);
    }

    @Test
    void touchUpdatedAt_setsLastUpdatedToNow() {
        StockLevel stock = new StockLevel();
        stock.touchUpdatedAt();
        assertThat(stock.getLastUpdated()).isNotNull();
    }

    @Test
    void defaultWarehouse_isMain() {
        StockLevel stock = new StockLevel();
        assertThat(stock.getWarehouse()).isEqualTo("MAIN");
    }
}
