package com.example.inventarymanagement.util;

import com.example.inventarymanagement.enums.Category;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryCodeGeneratorTest {

    @Test
    void generateSku_grocery_hasGROPrefix() {
        assertThat(InventoryCodeGenerator.generateSku(Category.GROCERY, 0)).startsWith("SKU-GRO-");
    }

    @Test
    void generateSku_electronics_hasELCPrefix() {
        assertThat(InventoryCodeGenerator.generateSku(Category.ELECTRONICS, 0)).startsWith("SKU-ELC-");
    }

    @Test
    void generateSku_clothing_hasCLOPrefix() {
        assertThat(InventoryCodeGenerator.generateSku(Category.CLOTHING, 0)).startsWith("SKU-CLO-");
    }

    @Test
    void generateSku_household_hasHHDPrefix() {
        assertThat(InventoryCodeGenerator.generateSku(Category.HOUSEHOLD, 0)).startsWith("SKU-HHD-");
    }

    @Test
    void generateSku_personalCare_hasPRCPrefix() {
        assertThat(InventoryCodeGenerator.generateSku(Category.PERSONAL_CARE, 0)).startsWith("SKU-PRC-");
    }

    @Test
    void generateSku_countZero_generatesSku0001() {
        String sku = InventoryCodeGenerator.generateSku(Category.GROCERY, 0);
        assertThat(sku).isEqualTo("SKU-GRO-0001");
    }

    @Test
    void generateSku_count41_generatesSku0042() {
        String sku = InventoryCodeGenerator.generateSku(Category.GROCERY, 41);
        assertThat(sku).isEqualTo("SKU-GRO-0042");
    }

    @Test
    void generateSku_count9999_generatesSkuWith4DigitPadding() {
        String sku = InventoryCodeGenerator.generateSku(Category.ELECTRONICS, 9998);
        assertThat(sku).isEqualTo("SKU-ELC-9999");
    }

    @ParameterizedTest
    @EnumSource(Category.class)
    void generateSku_allCategories_followSKUFormat(Category category) {
        String sku = InventoryCodeGenerator.generateSku(category, 0);
        assertThat(sku).matches("SKU-[A-Z]{3}-\\d{4}");
    }

    @Test
    void generatePoNumber_containsCurrentYear() {
        String poNumber = InventoryCodeGenerator.generatePoNumber(0);
        int year = LocalDate.now().getYear();
        assertThat(poNumber).contains(String.valueOf(year));
    }

    @Test
    void generatePoNumber_count41_generatesPN0042() {
        String poNumber = InventoryCodeGenerator.generatePoNumber(41);
        int year = LocalDate.now().getYear();
        assertThat(poNumber).isEqualTo("PO-" + year + "-0042");
    }

    @Test
    void generatePoNumber_count0_generatesFirstPoNumber() {
        String poNumber = InventoryCodeGenerator.generatePoNumber(0);
        int year = LocalDate.now().getYear();
        assertThat(poNumber).isEqualTo("PO-" + year + "-0001");
    }

    @Test
    void generatePoNumber_followsPOFormat() {
        String poNumber = InventoryCodeGenerator.generatePoNumber(5);
        assertThat(poNumber).matches("PO-\\d{4}-\\d{4}");
    }
}
