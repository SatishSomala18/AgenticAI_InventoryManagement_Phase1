package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.StockMovementResponse;
import com.example.inventarymanagement.entity.Product;
import com.example.inventarymanagement.entity.StockMovement;
import com.example.inventarymanagement.enums.MovementType;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.repository.StockMovementRepository;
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
class StockMovementServiceImplTest {

    @Mock
    private StockMovementRepository stockMovementRepository;

    @InjectMocks
    private StockMovementServiceImpl stockMovementService;

    @Test
    void getStockMovements_returnsAllMovementsInOrder() {
        when(stockMovementRepository.findAllByOrderByRecordedAtDesc())
                .thenReturn(List.of(buildMovement(1L), buildMovement(2L)));

        List<StockMovementResponse> result = stockMovementService.getStockMovements();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getId()).isEqualTo(1L);
    }

    @Test
    void getStockMovementById_existingId_returnsResponse() {
        when(stockMovementRepository.findById(10L)).thenReturn(Optional.of(buildMovement(10L)));

        StockMovementResponse result = stockMovementService.getStockMovementById(10L);

        assertThat(result.getId()).isEqualTo(10L);
        assertThat(result.getProductId()).isEqualTo(1L);
        assertThat(result.getMovementType()).isEqualTo(MovementType.RECEIPT);
    }

    @Test
    void getStockMovementById_notFound_throwsResourceNotFoundException() {
        when(stockMovementRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockMovementService.getStockMovementById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void getStockMovementsByProductId_returnsMovementsForProduct() {
        when(stockMovementRepository.findByProductIdOrderByRecordedAtDesc(5L))
                .thenReturn(List.of(buildMovement(3L)));

        List<StockMovementResponse> result = stockMovementService.getStockMovementsByProductId(5L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getProductSku()).isEqualTo("SKU-GRO-0001");
    }

    @Test
    void getStockMovements_emptyRepository_returnsEmptyList() {
        when(stockMovementRepository.findAllByOrderByRecordedAtDesc()).thenReturn(List.of());

        List<StockMovementResponse> result = stockMovementService.getStockMovements();

        assertThat(result).isEmpty();
    }

    private StockMovement buildMovement(long id) {
        Product product = new Product();
        product.setId(1L);
        product.setSku("SKU-GRO-0001");
        product.setName("Test Product");

        StockMovement movement = new StockMovement();
        movement.setId(id);
        movement.setProduct(product);
        movement.setMovementType(MovementType.RECEIPT);
        movement.setQuantity(50);
        movement.setReferenceNumber("REF-001");
        movement.setNotes("Test movement");
        movement.setRecordedAt(LocalDateTime.now());
        movement.setRecordedBy("system");
        return movement;
    }
}
