package com.example.inventarymanagement.mapper;

import com.example.inventarymanagement.dto.AlertResponse;
import com.example.inventarymanagement.entity.Alert;
import com.example.inventarymanagement.entity.Product;
import com.example.inventarymanagement.enums.AlertType;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class AlertMapperTest {

    private final AlertMapper alertMapper = new AlertMapper();

    @Test
    void toResponse_mapsAllFieldsCorrectly() {
        Product product = new Product();
        product.setId(5L);
        product.setSku("SKU-GRO-0001");
        product.setName("Basmati Rice");

        Alert alert = new Alert();
        alert.setId(1L);
        alert.setProduct(product);
        alert.setAlertType(AlertType.LOW_STOCK);
        alert.setMessage("Only 3 units left");
        alert.setIsResolved(false);
        LocalDateTime triggeredAt = LocalDateTime.of(2026, 1, 15, 10, 0);
        alert.setTriggeredAt(triggeredAt);

        AlertResponse response = alertMapper.toResponse(alert);

        assertThat(response.getId()).isEqualTo(1L);
        assertThat(response.getProductId()).isEqualTo(5L);
        assertThat(response.getProductSku()).isEqualTo("SKU-GRO-0001");
        assertThat(response.getProductName()).isEqualTo("Basmati Rice");
        assertThat(response.getAlertType()).isEqualTo(AlertType.LOW_STOCK);
        assertThat(response.getMessage()).isEqualTo("Only 3 units left");
        assertThat(response.getTriggeredAt()).isEqualTo(triggeredAt);
        assertThat(response.getResolved()).isFalse();
    }

    @Test
    void toResponse_resolvedAlert_setsResolvedTrue() {
        Product product = new Product();
        product.setId(2L);
        product.setSku("SKU-ELC-0001");
        product.setName("TV");

        Alert alert = new Alert();
        alert.setId(2L);
        alert.setProduct(product);
        alert.setAlertType(AlertType.OUT_OF_STOCK);
        alert.setMessage("Out of stock");
        alert.setIsResolved(true);
        alert.setTriggeredAt(LocalDateTime.now());

        AlertResponse response = alertMapper.toResponse(alert);

        assertThat(response.getResolved()).isTrue();
    }
}
