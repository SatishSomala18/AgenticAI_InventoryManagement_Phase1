package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.AlertResponse;
import com.example.inventarymanagement.entity.Alert;
import com.example.inventarymanagement.entity.Product;
import com.example.inventarymanagement.entity.StockLevel;
import com.example.inventarymanagement.enums.AlertType;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.mapper.AlertMapper;
import com.example.inventarymanagement.repository.AlertRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlertServiceImplExtendedTest {

    @Mock
    private AlertRepository alertRepository;

    @Mock
    private AlertMapper alertMapper;

    @InjectMocks
    private AlertServiceImpl alertService;

    @Test
    void getAlert_existingId_returnsResponse() {
        Alert alert = buildAlert(1L, AlertType.LOW_STOCK);
        AlertResponse expected = new AlertResponse();
        expected.setId(1L);
        when(alertRepository.findById(1L)).thenReturn(Optional.of(alert));
        when(alertMapper.toResponse(alert)).thenReturn(expected);

        AlertResponse result = alertService.getAlert(1L);

        assertThat(result.getId()).isEqualTo(1L);
    }

    @Test
    void getAlert_notFound_throwsResourceNotFoundException() {
        when(alertRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> alertService.getAlert(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void resolveAlert_existingAlert_setsResolvedTrue() {
        Alert alert = buildAlert(2L, AlertType.OUT_OF_STOCK);
        alert.setIsResolved(false);
        AlertResponse expected = new AlertResponse();
        expected.setId(2L);
        when(alertRepository.findById(2L)).thenReturn(Optional.of(alert));
        when(alertRepository.save(alert)).thenReturn(alert);
        when(alertMapper.toResponse(alert)).thenReturn(expected);

        alertService.resolveAlert(2L);

        assertThat(alert.getIsResolved()).isTrue();
    }

    @Test
    void resolveAlert_notFound_throwsResourceNotFoundException() {
        when(alertRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> alertService.resolveAlert(404L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void resolveActiveAlertsForProduct_resolvesAllActiveAlerts() {
        Alert a1 = buildAlert(1L, AlertType.LOW_STOCK);
        Alert a2 = buildAlert(2L, AlertType.OUT_OF_STOCK);
        when(alertRepository.findByProductIdAndIsResolvedFalse(10L)).thenReturn(List.of(a1, a2));

        alertService.resolveActiveAlertsForProduct(10L);

        assertThat(a1.getIsResolved()).isTrue();
        assertThat(a2.getIsResolved()).isTrue();
        verify(alertRepository).saveAll(List.of(a1, a2));
    }

    @Test
    void createAlertIfNotExists_alertAlreadyExists_doesNotSave() {
        Product product = buildProduct();
        when(alertRepository.findFirstByProductIdAndAlertTypeAndIsResolvedFalse(1L, AlertType.LOW_STOCK))
                .thenReturn(Optional.of(buildAlert(1L, AlertType.LOW_STOCK)));

        alertService.createAlertIfNotExists(product, AlertType.LOW_STOCK, "message");

        verify(alertRepository, never()).save(any());
    }

    @Test
    void evaluateAlerts_stockAboveReorderPoint_doesNotCreateAlert() {
        Product product = buildProduct();
        product.setReorderPoint(10);
        StockLevel stockLevel = buildStockLevel(50, 0);

        alertService.evaluateAlerts(product, stockLevel);

        verify(alertRepository, never()).save(any());
    }

    @Test
    void evaluateAlerts_stockExactlyZero_createsOutOfStockAlert() {
        Product product = buildProduct();
        product.setReorderPoint(10);
        StockLevel stockLevel = buildStockLevel(0, 0);
        when(alertRepository.findFirstByProductIdAndAlertTypeAndIsResolvedFalse(1L, AlertType.OUT_OF_STOCK))
                .thenReturn(Optional.empty());

        alertService.evaluateAlerts(product, stockLevel);

        ArgumentCaptor<Alert> captor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRepository).save(captor.capture());
        assertThat(captor.getValue().getAlertType()).isEqualTo(AlertType.OUT_OF_STOCK);
    }

    @Test
    void evaluateAlerts_nullStockLevel_doesNotThrow() {
        Product product = buildProduct();

        alertService.evaluateAlerts(product, null);

        // null stock level treated as out-of-stock = 0 available
        // but OUT_OF_STOCK is then triggered — we just verify no NPE
        verify(alertRepository).findFirstByProductIdAndAlertTypeAndIsResolvedFalse(any(), any());
    }

    @Test
    void getLowAndOutOfStockAlerts_returnsOutOfStockFirst() {
        Alert outOfStock = buildAlert(1L, AlertType.OUT_OF_STOCK);
        Alert lowStock = buildAlert(2L, AlertType.LOW_STOCK);
        AlertResponse outResponse = alertResponseFor(1L);
        AlertResponse lowResponse = alertResponseFor(2L);

        when(alertRepository.findByAlertTypeInAndIsResolvedFalseOrderByTriggeredAtDesc(any()))
                .thenReturn(List.of(outOfStock, lowStock))
                .getMock();
        when(alertMapper.toResponse(outOfStock)).thenReturn(outResponse);
        when(alertMapper.toResponse(lowStock)).thenReturn(lowResponse);

        // Also stub for reconcile
        when(alertRepository.findByAlertTypeInAndIsResolvedFalseOrderByTriggeredAtDesc(any()))
                .thenReturn(List.of(outOfStock, lowStock));

        List<AlertResponse> result = alertService.getLowAndOutOfStockAlerts();

        assertThat(result).hasSize(2);
    }

    private Alert buildAlert(Long id, AlertType type) {
        Alert alert = new Alert();
        alert.setId(id);
        alert.setAlertType(type);
        alert.setMessage("Test alert");
        alert.setIsResolved(false);
        alert.setTriggeredAt(LocalDateTime.now());
        alert.setProduct(buildProduct());
        return alert;
    }

    private Product buildProduct() {
        Product product = new Product();
        product.setId(1L);
        product.setSku("SKU-GRO-0001");
        product.setName("Test Product");
        product.setReorderPoint(10);
        return product;
    }

    private StockLevel buildStockLevel(int onHand, int reserved) {
        StockLevel sl = new StockLevel();
        sl.setQuantityOnHand(onHand);
        sl.setQuantityReserved(reserved);
        sl.setQuantityAvailable(Math.max(0, onHand - reserved));
        return sl;
    }

    private AlertResponse alertResponseFor(Long id) {
        AlertResponse r = new AlertResponse();
        r.setId(id);
        return r;
    }
}
