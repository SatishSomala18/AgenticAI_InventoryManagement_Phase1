package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.ProductResponse;
import com.example.inventarymanagement.entity.Product;
import com.example.inventarymanagement.entity.StockLevel;
import com.example.inventarymanagement.enums.Category;
import com.example.inventarymanagement.exception.BusinessRuleException;
import com.example.inventarymanagement.exception.BusinessValidationException;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.repository.POItemRepository;
import com.example.inventarymanagement.repository.ProductRepository;
import com.example.inventarymanagement.repository.PurchaseOrderRepository;
import com.example.inventarymanagement.repository.StockLevelRepository;
import com.example.inventarymanagement.repository.StockMovementRepository;
import com.example.inventarymanagement.repository.SupplierRepository;
import com.example.inventarymanagement.repository.UserRepository;
import com.example.inventarymanagement.service.AlertService;
import com.example.inventarymanagement.dto.StockMovementRequest;
import com.example.inventarymanagement.enums.MovementType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceImplTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private POItemRepository poItemRepository;

    @Mock
    private SupplierRepository supplierRepository;

    @Mock
    private StockLevelRepository stockLevelRepository;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AlertService alertService;

    @InjectMocks
    private ProductServiceImpl productService;

    @Test
    void getProducts_noFilters_returnsAllProducts() {
        when(productRepository.findAll()).thenReturn(List.of(buildProduct(1L), buildProduct(2L)));

        List<ProductResponse> result = productService.getProducts(null, null);

        assertThat(result).hasSize(2);
    }

    @Test
    void getProducts_categoryFilter_returnsCategoryProducts() {
        when(productRepository.findByCategory(Category.GROCERY)).thenReturn(List.of(buildProduct(1L)));

        List<ProductResponse> result = productService.getProducts(Category.GROCERY, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getCategory()).isEqualTo(Category.GROCERY);
    }

    @Test
    void getProducts_lowStockFilter_returnsLowStockProducts() {
        Product product = buildProduct(1L);
        StockLevel lowStock = buildStockLevel(5, 0);
        product.setStockLevel(lowStock);
        when(productRepository.findLowStockProducts()).thenReturn(List.of(product));

        List<ProductResponse> result = productService.getProducts(null, true);

        assertThat(result).hasSize(1);
    }

    @Test
    void getProducts_lowStockWithCategory_filtersCorrectly() {
        Product groceryProduct = buildProduct(1L);
        groceryProduct.setCategory(Category.GROCERY);
        Product electronicsProduct = buildProduct(2L);
        electronicsProduct.setCategory(Category.ELECTRONICS);
        when(productRepository.findLowStockProducts()).thenReturn(List.of(groceryProduct, electronicsProduct));

        List<ProductResponse> result = productService.getProducts(Category.GROCERY, true);

        assertThat(result).hasSize(1);
    }

    @Test
    void deleteProduct_withPurchaseOrderHistory_throwsBusinessRuleException() {
        when(productRepository.findById(10L)).thenReturn(Optional.of(buildProduct(10L)));
        when(poItemRepository.existsByProductId(10L)).thenReturn(true);

        assertThatThrownBy(() -> productService.deleteProduct(10L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("purchase order");
    }

    @Test
    void deleteProduct_notFound_throwsResourceNotFoundException() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.deleteProduct(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateProduct_notFound_throwsResourceNotFoundException() {
        when(productRepository.findById(55L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.updateProduct(55L,
                new com.example.inventarymanagement.dto.ProductUpdateRequest()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateStock_insufficientStock_throwsBusinessValidationException() {
        Product product = buildProduct(1L);
        StockLevel stockLevel = buildStockLevel(5, 0);
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(stockLevelRepository.findByProductId(1L)).thenReturn(Optional.of(stockLevel));

        StockMovementRequest request = new StockMovementRequest();
        request.setMovementType(MovementType.SALE);
        request.setQuantity(100);

        assertThatThrownBy(() -> productService.updateStock(1L, request))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("Insufficient stock");
    }

    @Test
    void updateStock_notFound_throwsResourceNotFoundException() {
        when(productRepository.findById(77L)).thenReturn(Optional.empty());

        StockMovementRequest request = new StockMovementRequest();
        request.setMovementType(MovementType.RECEIPT);
        request.setQuantity(10);

        assertThatThrownBy(() -> productService.updateStock(77L, request))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getProductWithMovements_notFound_throwsResourceNotFoundException() {
        when(productRepository.findById(88L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.getProductWithMovements(88L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getProductMovements_notFound_throwsResourceNotFoundException() {
        when(productRepository.existsById(33L)).thenReturn(false);

        assertThatThrownBy(() -> productService.getProductMovements(33L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getDashboard_emptyProductList_returnsZeroCounts() {
        when(productRepository.findAll()).thenReturn(List.of());
        when(purchaseOrderRepository.countByStatusIn(any())).thenReturn(0L);

        var dashboard = productService.getDashboard();

        assertThat(dashboard.getTotalProducts()).isZero();
        assertThat(dashboard.getLowStockCount()).isZero();
        assertThat(dashboard.getOutOfStockCount()).isZero();
        assertThat(dashboard.getTotalStockValue()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    private Product buildProduct(Long id) {
        Product product = new Product();
        product.setId(id);
        product.setSku("SKU-GRO-000" + id);
        product.setName("Product " + id);
        product.setCategory(Category.GROCERY);
        product.setUnitPrice(BigDecimal.valueOf(10.00));
        product.setCostPrice(BigDecimal.valueOf(7.00));
        product.setUnitOfMeasure("pieces");
        product.setReorderPoint(10);
        product.setReorderQuantity(50);
        product.setStockLevel(buildStockLevel(100, 0));
        return product;
    }

    private StockLevel buildStockLevel(int onHand, int reserved) {
        StockLevel sl = new StockLevel();
        sl.setQuantityOnHand(onHand);
        sl.setQuantityReserved(reserved);
        sl.setQuantityAvailable(Math.max(0, onHand - reserved));
        return sl;
    }

    @Test
    void createProduct_withoutSupplier_returnsResponse() {
        Product saved = buildProduct(10L);
        StockLevel sl = buildStockLevel(0, 0);
        saved.setStockLevel(sl);

        when(productRepository.countBySkuPrefix(any())).thenReturn(0L);
        when(productRepository.findBySku(any())).thenReturn(Optional.empty());
        when(productRepository.save(any())).thenReturn(saved);
        when(stockLevelRepository.save(any())).thenReturn(sl);

        com.example.inventarymanagement.dto.ProductCreateRequest req = new com.example.inventarymanagement.dto.ProductCreateRequest();
        req.setName("Test Product");
        req.setCategory(Category.GROCERY);
        req.setUnitPrice(BigDecimal.TEN);
        req.setCostPrice(BigDecimal.valueOf(7));
        req.setUnitOfMeasure("pieces");
        req.setReorderPoint(10);
        req.setReorderQuantity(50);
        req.setInitialQuantityOnHand(0);

        ProductResponse result = productService.createProduct(req);

        assertThat(result).isNotNull();
    }

    @Test
    void createProduct_withInitialStock_createsOpeningMovement() {
        Product saved = buildProduct(11L);
        StockLevel sl = buildStockLevel(50, 0);
        saved.setStockLevel(sl);

        when(productRepository.countBySkuPrefix(any())).thenReturn(0L);
        when(productRepository.findBySku(any())).thenReturn(Optional.empty());
        when(productRepository.save(any())).thenReturn(saved);
        when(stockLevelRepository.save(any())).thenReturn(sl);
        when(stockMovementRepository.save(any()))
                .thenReturn(new com.example.inventarymanagement.entity.StockMovement());

        com.example.inventarymanagement.dto.ProductCreateRequest req = new com.example.inventarymanagement.dto.ProductCreateRequest();
        req.setName("Stocked Product");
        req.setCategory(Category.ELECTRONICS);
        req.setUnitPrice(BigDecimal.valueOf(50));
        req.setCostPrice(BigDecimal.valueOf(30));
        req.setUnitOfMeasure("units");
        req.setReorderPoint(5);
        req.setReorderQuantity(20);
        req.setInitialQuantityOnHand(50);

        ProductResponse result = productService.createProduct(req);

        assertThat(result).isNotNull();
    }

    @Test
    void getLowStockAlerts_returnsAlerts() {
        when(alertService.getLowAndOutOfStockAlerts()).thenReturn(List.of());

        var alerts = productService.getLowStockAlerts();

        assertThat(alerts).isNotNull();
    }

    @Test
    void getProductWithMovements_found_returnsDetails() {
        Product product = buildProduct(1L);
        StockLevel sl = buildStockLevel(10, 0);
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(stockLevelRepository.findByProductId(1L)).thenReturn(Optional.of(sl));
        when(stockMovementRepository.findTop20ByProductIdOrderByRecordedAtDesc(1L)).thenReturn(List.of());

        var result = productService.getProductWithMovements(1L);

        assertThat(result).isNotNull();
    }

    @Test
    void getProductMovements_found_returnsMovements() {
        when(productRepository.existsById(1L)).thenReturn(true);
        when(stockMovementRepository.findByProductIdOrderByRecordedAtDesc(1L)).thenReturn(List.of());

        var result = productService.getProductMovements(1L);

        assertThat(result).isNotNull();
    }
}
