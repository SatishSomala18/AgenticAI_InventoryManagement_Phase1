package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.*;
import com.example.inventarymanagement.entity.*;
import com.example.inventarymanagement.enums.MovementType;
import com.example.inventarymanagement.enums.POStatus;
import com.example.inventarymanagement.exception.BusinessValidationException;
import com.example.inventarymanagement.exception.InvalidStateTransitionException;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.repository.*;
import com.example.inventarymanagement.service.AlertService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderServiceImplTest {

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;
    @Mock
    private SupplierRepository supplierRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private StockLevelRepository stockLevelRepository;
    @Mock
    private StockMovementRepository stockMovementRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AlertService alertService;

    @InjectMocks
    private PurchaseOrderServiceImpl service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "pocId", "POC-07");
        SecurityContextHolder.clearContext();
    }

    // ── GET ALL ──────────────────────────────────────────────────────────────

    @Test
    void getPurchaseOrders_noFilter_returnsAll() {
        when(purchaseOrderRepository.findAll()).thenReturn(List.of(buildPO(1L, POStatus.DRAFT)));

        List<PurchaseOrderResponse> result = service.getPurchaseOrders(null, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getStatus()).isEqualTo(POStatus.DRAFT);
    }

    @Test
    void getPurchaseOrders_statusFilter_returnsByStatus() {
        when(purchaseOrderRepository.findByStatus(POStatus.SUBMITTED))
                .thenReturn(List.of(buildPO(2L, POStatus.SUBMITTED)));

        List<PurchaseOrderResponse> result = service.getPurchaseOrders(POStatus.SUBMITTED, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getStatus()).isEqualTo(POStatus.SUBMITTED);
    }

    @Test
    void getPurchaseOrders_supplierFilter_returnsBySupplier() {
        when(purchaseOrderRepository.findBySupplierId(5L))
                .thenReturn(List.of(buildPO(3L, POStatus.DRAFT)));

        List<PurchaseOrderResponse> result = service.getPurchaseOrders(null, 5L);

        assertThat(result).hasSize(1);
    }

    @Test
    void getPurchaseOrders_bothFilters_returnsByStatusAndSupplier() {
        when(purchaseOrderRepository.findByStatusAndSupplierId(POStatus.DRAFT, 5L))
                .thenReturn(List.of(buildPO(4L, POStatus.DRAFT)));

        List<PurchaseOrderResponse> result = service.getPurchaseOrders(POStatus.DRAFT, 5L);

        assertThat(result).hasSize(1);
    }

    // ── GET BY ID ────────────────────────────────────────────────────────────

    @Test
    void getPurchaseOrderById_found_returnsResponse() {
        when(purchaseOrderRepository.findById(10L)).thenReturn(Optional.of(buildPO(10L, POStatus.DRAFT)));

        PurchaseOrderResponse result = service.getPurchaseOrderById(10L);

        assertThat(result.getId()).isEqualTo(10L);
        assertThat(result.getPoNumber()).isEqualTo("PO-2024-0001");
    }

    @Test
    void getPurchaseOrderById_notFound_throwsResourceNotFoundException() {
        when(purchaseOrderRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getPurchaseOrderById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    // ── CREATE ───────────────────────────────────────────────────────────────

    @Test
    void createPurchaseOrder_validRequest_returnsSavedResponse() {
        Supplier supplier = buildSupplier(1L);
        Product product = buildProduct(1L, supplier);
        PurchaseOrder saved = buildPOWithItems(1L, POStatus.DRAFT, supplier, product);

        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier));
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(purchaseOrderRepository.countByPoNumberPrefix(anyString())).thenReturn(0L);
        when(purchaseOrderRepository.existsByPoNumber(anyString())).thenReturn(false);
        when(purchaseOrderRepository.save(any())).thenReturn(saved);

        PurchaseOrderResponse result = service.createPurchaseOrder(buildCreateRequest(1L, 1L));

        assertThat(result).isNotNull();
        assertThat(result.getSupplierId()).isEqualTo(1L);
        verify(purchaseOrderRepository).save(any(PurchaseOrder.class));
    }

    @Test
    void createPurchaseOrder_supplierNotFound_throwsResourceNotFoundException() {
        when(supplierRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createPurchaseOrder(buildCreateRequest(99L, 1L)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Supplier");
    }

    @Test
    void createPurchaseOrder_productNotFound_throwsResourceNotFoundException() {
        when(supplierRepository.findById(1L)).thenReturn(Optional.of(buildSupplier(1L)));
        when(productRepository.findById(99L)).thenReturn(Optional.empty());
        when(purchaseOrderRepository.countByPoNumberPrefix(anyString())).thenReturn(0L);
        when(purchaseOrderRepository.existsByPoNumber(anyString())).thenReturn(false);

        assertThatThrownBy(() -> service.createPurchaseOrder(buildCreateRequest(1L, 99L)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Product");
    }

    @Test
    void createPurchaseOrder_productNoSupplier_throwsBusinessValidationException() {
        Supplier supplier = buildSupplier(1L);
        Product product = buildProduct(1L, null); // no supplier on product

        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier));
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(purchaseOrderRepository.countByPoNumberPrefix(anyString())).thenReturn(0L);
        when(purchaseOrderRepository.existsByPoNumber(anyString())).thenReturn(false);

        assertThatThrownBy(() -> service.createPurchaseOrder(buildCreateRequest(1L, 1L)))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("not mapped");
    }

    @Test
    void createPurchaseOrder_productBelongsToDifferentSupplier_throwsBusinessValidationException() {
        Supplier supplier1 = buildSupplier(1L);
        Supplier supplier2 = buildSupplier(2L);
        Product product = buildProduct(1L, supplier2); // product belongs to supplier2

        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier1));
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(purchaseOrderRepository.countByPoNumberPrefix(anyString())).thenReturn(0L);
        when(purchaseOrderRepository.existsByPoNumber(anyString())).thenReturn(false);

        assertThatThrownBy(() -> service.createPurchaseOrder(buildCreateRequest(1L, 1L)))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("does not belong");
    }

    // ── UPDATE STATUS ─────────────────────────────────────────────────────────

    @Test
    void updateStatus_validTransition_draftToSubmitted() {
        PurchaseOrder po = buildPO(1L, POStatus.DRAFT);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        PurchaseOrderResponse result = service.updateStatus(1L, POStatus.SUBMITTED);

        assertThat(result).isNotNull();
        verify(purchaseOrderRepository).save(po);
    }

    @Test
    void updateStatus_sameStatus_doesNotThrow() {
        PurchaseOrder po = buildPO(1L, POStatus.DRAFT);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        PurchaseOrderResponse result = service.updateStatus(1L, POStatus.DRAFT);

        assertThat(result).isNotNull();
    }

    @Test
    void updateStatus_invalidTransition_throwsInvalidStateTransitionException() {
        PurchaseOrder po = buildPO(1L, POStatus.RECEIVED);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));

        assertThatThrownBy(() -> service.updateStatus(1L, POStatus.DRAFT))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void updateStatus_cancelledOrder_throwsInvalidStateTransitionException() {
        PurchaseOrder po = buildPO(1L, POStatus.CANCELLED);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));

        assertThatThrownBy(() -> service.updateStatus(1L, POStatus.SUBMITTED))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void updateStatus_notFound_throwsResourceNotFoundException() {
        when(purchaseOrderRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateStatus(99L, POStatus.SUBMITTED))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ── RECEIVE ───────────────────────────────────────────────────────────────

    @Test
    void receivePurchaseOrder_submittedOrder_updatesStockAndReturnsResponse() {
        Supplier supplier = buildSupplier(1L);
        Product product = buildProduct(1L, supplier);
        PurchaseOrder po = buildPOWithItems(1L, POStatus.SUBMITTED, supplier, product);
        StockLevel stockLevel = buildStockLevel(product, 10);

        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(stockLevelRepository.findByProductId(1L)).thenReturn(Optional.of(stockLevel));
        when(stockLevelRepository.save(any())).thenReturn(stockLevel);
        when(stockMovementRepository.save(any())).thenReturn(new StockMovement());
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        PurchaseOrderResponse result = service.receivePurchaseOrder(1L);

        assertThat(result).isNotNull();
        verify(stockLevelRepository).save(stockLevel);
        verify(stockMovementRepository).save(any(StockMovement.class));
        verify(alertService).resolveActiveAlertsForProduct(1L);
        verify(alertService).evaluateAlerts(eq(product), eq(stockLevel));
    }

    @Test
    void receivePurchaseOrder_acknowledgedOrder_succeeds() {
        Supplier supplier = buildSupplier(1L);
        Product product = buildProduct(1L, supplier);
        PurchaseOrder po = buildPOWithItems(1L, POStatus.ACKNOWLEDGED, supplier, product);
        StockLevel stockLevel = buildStockLevel(product, 5);

        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(stockLevelRepository.findByProductId(1L)).thenReturn(Optional.of(stockLevel));
        when(stockLevelRepository.save(any())).thenReturn(stockLevel);
        when(stockMovementRepository.save(any())).thenReturn(new StockMovement());
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        PurchaseOrderResponse result = service.receivePurchaseOrder(1L);

        assertThat(result).isNotNull();
    }

    @Test
    void receivePurchaseOrder_draftOrder_throwsInvalidStateTransitionException() {
        PurchaseOrder po = buildPO(1L, POStatus.DRAFT);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));

        assertThatThrownBy(() -> service.receivePurchaseOrder(1L))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void receivePurchaseOrder_stockLevelNotFound_throwsResourceNotFoundException() {
        Supplier supplier = buildSupplier(1L);
        Product product = buildProduct(1L, supplier);
        PurchaseOrder po = buildPOWithItems(1L, POStatus.SUBMITTED, supplier, product);

        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(stockLevelRepository.findByProductId(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.receivePurchaseOrder(1L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Stock level");
    }

    @Test
    void receivePurchaseOrder_notFound_throwsResourceNotFoundException() {
        when(purchaseOrderRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.receivePurchaseOrder(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void receivePurchaseOrder_withAuthenticatedUser_setsReceivedBy() {
        Supplier supplier = buildSupplier(1L);
        Product product = buildProduct(1L, supplier);
        PurchaseOrder po = buildPOWithItems(1L, POStatus.SUBMITTED, supplier, product);
        StockLevel stockLevel = buildStockLevel(product, 10);

        mockAuthentication("manager@example.com", "ROLE_STORE_MANAGER");
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(stockLevelRepository.findByProductId(1L)).thenReturn(Optional.of(stockLevel));
        when(stockLevelRepository.save(any())).thenReturn(stockLevel);
        when(stockMovementRepository.save(any())).thenReturn(new StockMovement());
        when(purchaseOrderRepository.save(any())).thenReturn(po);
        when(userRepository.findByEmail("manager@example.com")).thenReturn(Optional.empty());

        PurchaseOrderResponse result = service.receivePurchaseOrder(1L);

        assertThat(result).isNotNull();
        SecurityContextHolder.clearContext();
    }

    // ── STATUS TRANSITION COVERAGE ────────────────────────────────────────────

    @Test
    void updateStatus_submittedToAcknowledged_succeeds() {
        PurchaseOrder po = buildPO(1L, POStatus.SUBMITTED);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        service.updateStatus(1L, POStatus.ACKNOWLEDGED);

        verify(purchaseOrderRepository).save(po);
    }

    @Test
    void updateStatus_submittedToCancelled_succeeds() {
        PurchaseOrder po = buildPO(1L, POStatus.SUBMITTED);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        service.updateStatus(1L, POStatus.CANCELLED);

        verify(purchaseOrderRepository).save(po);
    }

    @Test
    void updateStatus_acknowledgedToCancelled_succeeds() {
        PurchaseOrder po = buildPO(1L, POStatus.ACKNOWLEDGED);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        service.updateStatus(1L, POStatus.CANCELLED);

        verify(purchaseOrderRepository).save(po);
    }

    @Test
    void updateStatus_draftToCancelled_succeeds() {
        PurchaseOrder po = buildPO(1L, POStatus.DRAFT);
        when(purchaseOrderRepository.findById(1L)).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.save(any())).thenReturn(po);

        service.updateStatus(1L, POStatus.CANCELLED);

        verify(purchaseOrderRepository).save(po);
    }

    // ── HELPERS ───────────────────────────────────────────────────────────────

    private PurchaseOrder buildPO(Long id, POStatus status) {
        Supplier supplier = buildSupplier(1L);
        PurchaseOrder po = new PurchaseOrder();
        po.setId(id);
        po.setPoNumber("PO-2024-0001");
        po.setSupplier(supplier);
        po.setStatus(status);
        po.setOrderDate(LocalDate.now());
        po.setExpectedDelivery(LocalDate.now().plusDays(7));
        po.setTotalAmount(BigDecimal.valueOf(100));
        po.setCreatedBy("system");
        po.setItems(new ArrayList<>());
        return po;
    }

    private PurchaseOrder buildPOWithItems(Long id, POStatus status, Supplier supplier, Product product) {
        PurchaseOrder po = new PurchaseOrder();
        po.setId(id);
        po.setPoNumber("PO-2024-0001");
        po.setSupplier(supplier);
        po.setStatus(status);
        po.setOrderDate(LocalDate.now());
        po.setExpectedDelivery(LocalDate.now().plusDays(7));
        po.setTotalAmount(BigDecimal.valueOf(500));
        po.setCreatedBy("system");

        POItem item = new POItem();
        item.setId(1L);
        item.setPurchaseOrder(po);
        item.setProduct(product);
        item.setQuantityOrdered(10);
        item.setQuantityReceived(null);
        item.setUnitCost(BigDecimal.valueOf(50));
        po.setItems(List.of(item));
        return po;
    }

    private Supplier buildSupplier(Long id) {
        Supplier s = new Supplier();
        s.setId(id);
        s.setName("Test Supplier " + id);
        return s;
    }

    private Product buildProduct(Long id, Supplier supplier) {
        Product p = new Product();
        p.setId(id);
        p.setSku("SKU-ELEC-0001");
        p.setName("Test Product " + id);
        p.setSupplier(supplier);
        return p;
    }

    private StockLevel buildStockLevel(Product product, int qty) {
        StockLevel sl = new StockLevel();
        sl.setId(1L);
        sl.setProduct(product);
        sl.setWarehouse("WH-01");
        sl.setQuantityOnHand(qty);
        sl.setQuantityReserved(0);
        sl.setQuantityAvailable(qty);
        return sl;
    }

    private PurchaseOrderCreateRequest buildCreateRequest(Long supplierId, Long productId) {
        PurchaseOrderItemRequest item = new PurchaseOrderItemRequest();
        item.setProductId(productId);
        item.setQuantityOrdered(5);
        item.setQuantityReceived(0);
        item.setUnitCost(BigDecimal.valueOf(100));

        PurchaseOrderCreateRequest request = new PurchaseOrderCreateRequest();
        request.setSupplierId(supplierId);
        request.setOrderDate(LocalDate.now());
        request.setExpectedDelivery(LocalDate.now().plusDays(7));
        request.setItems(List.of(item));
        return request;
    }

    private void mockAuthentication(String username, String role) {
        Authentication auth = mock(Authentication.class);
        SecurityContext ctx = mock(SecurityContext.class);
        GrantedAuthority authority = () -> role;
        when(auth.isAuthenticated()).thenReturn(true);
        when(auth.getName()).thenReturn(username);
        when((Collection) auth.getAuthorities()).thenReturn(List.of(authority));
        when(ctx.getAuthentication()).thenReturn(auth);
        SecurityContextHolder.setContext(ctx);
    }
}
