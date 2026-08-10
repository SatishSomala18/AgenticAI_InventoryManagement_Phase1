package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.StockLevelResponse;
import com.example.inventarymanagement.entity.Product;
import com.example.inventarymanagement.entity.StockLevel;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.repository.StockLevelRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StockLevelServiceImplTest {

    @Mock
    private StockLevelRepository stockLevelRepository;

    @InjectMocks
    private StockLevelServiceImpl stockLevelService;

    @Test
    void getStockLevels_returnsAllLevels() {
        when(stockLevelRepository.findAll()).thenReturn(List.of(buildStockLevel(1L), buildStockLevel(2L)));

        List<StockLevelResponse> result = stockLevelService.getStockLevels();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getId()).isEqualTo(1L);
        assertThat(result.get(1).getId()).isEqualTo(2L);
    }

    @Test
    void getStockLevels_emptyRepository_returnsEmptyList() {
        when(stockLevelRepository.findAll()).thenReturn(List.of());

        List<StockLevelResponse> result = stockLevelService.getStockLevels();

        assertThat(result).isEmpty();
    }

    @Test
    void getStockLevelByProductId_found_returnsResponse() {
        when(stockLevelRepository.findByProductId(10L)).thenReturn(Optional.of(buildStockLevel(5L)));

        StockLevelResponse result = stockLevelService.getStockLevelByProductId(10L);

        assertThat(result.getId()).isEqualTo(5L);
        assertThat(result.getProductId()).isEqualTo(1L);
        assertThat(result.getProductSku()).isEqualTo("SKU-ELEC-0001");
        assertThat(result.getProductName()).isEqualTo("Test Product");
        assertThat(result.getWarehouse()).isEqualTo("WH-MAIN");
        assertThat(result.getQuantityOnHand()).isEqualTo(100);
        assertThat(result.getQuantityReserved()).isEqualTo(10);
        assertThat(result.getQuantityAvailable()).isEqualTo(90);
    }

    @Test
    void getStockLevelByProductId_notFound_throwsResourceNotFoundException() {
        when(stockLevelRepository.findByProductId(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockLevelService.getStockLevelByProductId(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void getStockLevelByProductId_setsAllResponseFields() {
        StockLevel sl = buildStockLevel(7L);
        when(stockLevelRepository.findByProductId(1L)).thenReturn(Optional.of(sl));

        StockLevelResponse response = stockLevelService.getStockLevelByProductId(1L);

        assertThat(response.getLastUpdated()).isNotNull();
    }

    private StockLevel buildStockLevel(Long id) {
        Product product = new Product();
        product.setId(1L);
        product.setSku("SKU-ELEC-0001");
        product.setName("Test Product");

        StockLevel sl = new StockLevel();
        sl.setId(id);
        sl.setProduct(product);
        sl.setWarehouse("WH-MAIN");
        sl.setQuantityOnHand(100);
        sl.setQuantityReserved(10);
        sl.setQuantityAvailable(90);
        sl.setLastUpdated(LocalDateTime.now());
        return sl;
    }
}
