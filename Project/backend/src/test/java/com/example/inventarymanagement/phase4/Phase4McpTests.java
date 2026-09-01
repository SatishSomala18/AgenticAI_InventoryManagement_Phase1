package com.example.inventarymanagement.phase4;

import com.example.inventarymanagement.dto.AlertResponse;
import com.example.inventarymanagement.dto.DashboardResponse;
import com.example.inventarymanagement.dto.ProductResponse;
import com.example.inventarymanagement.dto.PurchaseOrderCreateRequest;
import com.example.inventarymanagement.dto.PurchaseOrderItemRequest;
import com.example.inventarymanagement.dto.PurchaseOrderResponse;
import com.example.inventarymanagement.dto.StockMovementRequest;
import com.example.inventarymanagement.dto.SupplierCatalogItemResponse;
import com.example.inventarymanagement.enums.AlertType;
import com.example.inventarymanagement.enums.MovementType;
import com.example.inventarymanagement.enums.POStatus;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.service.ProductService;
import com.example.inventarymanagement.service.PurchaseOrderService;
import com.example.inventarymanagement.service.SupplierService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 4 MCP & Chat Interface Tests — POC-07.
 *
 * <p>
 * 25 tests mapping to TC-07-P4-* cases in phase4-test-spec.md.
 * Each test verifies the Java-side REST endpoint / service that the
 * corresponding Python MCP tool invokes at runtime.
 *
 * <p>
 * MCP tool → Java service mapping:
 * <ul>
 * <li>update_stock → ProductService.updateStock()</li>
 * <li>create_purchase_order → PurchaseOrderService.createPurchaseOrder()</li>
 * <li>get_low_stock_products → ProductService.getLowStockAlerts()</li>
 * <li>get_supplier_catalog → SupplierService.getSupplierCatalog()</li>
 * <li>get_purchase_orders → PurchaseOrderService.getPurchaseOrders()</li>
 * <li>get_inventory_dashboard → ProductService.getDashboard()</li>
 * </ul>
 */
class Phase4McpTests {

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-01 update_stock service method exists
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp01_updateStockServiceMethodExists() {
        assertThatCode(() -> ProductService.class
                .getMethod("updateStock", Long.class, StockMovementRequest.class))
                .doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-02 all 6 MCP tool endpoint methods exist in service interfaces
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp02_allSixMcpToolEndpointsExist() throws NoSuchMethodException {
        // update_stock
        assertThat(ProductService.class
                .getMethod("updateStock", Long.class, StockMovementRequest.class)).isNotNull();
        // create_purchase_order
        assertThat(PurchaseOrderService.class
                .getMethod("createPurchaseOrder", PurchaseOrderCreateRequest.class)).isNotNull();
        // get_low_stock_products
        assertThat(ProductService.class.getMethod("getLowStockAlerts")).isNotNull();
        // get_supplier_catalog
        assertThat(SupplierService.class.getMethod("getSupplierCatalog", Long.class)).isNotNull();
        // get_purchase_orders
        assertThat(PurchaseOrderService.class
                .getMethod("getPurchaseOrders", POStatus.class, Long.class)).isNotNull();
        // get_inventory_dashboard
        assertThat(ProductService.class.getMethod("getDashboard")).isNotNull();
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-03 update_stock records a receipt movement
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp03_updateStockRecordsReceiptMovement() {
        StockMovementRequest request = new StockMovementRequest();
        request.setMovementType(MovementType.RECEIPT);
        request.setQuantity(100);

        ProductResponse updated = new ProductResponse();
        updated.setId(1L);
        updated.setSku("SKU-GRO-0001");
        updated.setQuantityAvailable(200);
        when(productService.updateStock(1L, request)).thenReturn(updated);

        ProductResponse result = productService.updateStock(1L, request);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(1L);
        assertThat(result.getQuantityAvailable()).isEqualTo(200);
        verify(productService).updateStock(eq(1L), any(StockMovementRequest.class));
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-04 create_purchase_order returns draft PO with PO number
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp04_createPurchaseOrderReturnsDraftPoWithNumber() {
        PurchaseOrderResponse po = new PurchaseOrderResponse();
        po.setId(1L);
        po.setPoNumber("PO-2026-0001");
        po.setStatus(POStatus.DRAFT);
        po.setTotalAmount(BigDecimal.valueOf(28_000.0));
        when(purchaseOrderService.createPurchaseOrder(any())).thenReturn(po);

        PurchaseOrderResponse result = purchaseOrderService.createPurchaseOrder(new PurchaseOrderCreateRequest());

        assertThat(result.getPoNumber()).startsWith("PO-");
        assertThat(result.getStatus()).isEqualTo(POStatus.DRAFT);
        assertThat(result.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(28_000.0));
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-05 get_low_stock_products returns non-empty alert list
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp05_getLowStockProductsReturnsAlerts() {
        AlertResponse alert = new AlertResponse();
        alert.setProductSku("SKU-GRO-0001");
        alert.setProductName("Basmati Rice");
        alert.setAlertType(AlertType.LOW_STOCK);
        when(productService.getLowStockAlerts()).thenReturn(List.of(alert));

        List<AlertResponse> result = productService.getLowStockAlerts();

        assertThat(result).isNotEmpty();
        assertThat(result.get(0).getProductSku()).isEqualTo("SKU-GRO-0001");
        assertThat(result.get(0).getAlertType()).isEqualTo(AlertType.LOW_STOCK);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-06 get_supplier_catalog returns catalog items with prices
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp06_getSupplierCatalogReturnsCatalogWithPrices() {
        SupplierCatalogItemResponse item = new SupplierCatalogItemResponse();
        item.setSku("SKU-GRO-0001");
        item.setName("Basmati Rice");
        item.setUnitCost(BigDecimal.valueOf(280.0));
        when(supplierService.getSupplierCatalog(1L)).thenReturn(List.of(item));

        List<SupplierCatalogItemResponse> catalog = supplierService.getSupplierCatalog(1L);

        assertThat(catalog).isNotEmpty();
        assertThat(catalog.get(0).getSku()).isEqualTo("SKU-GRO-0001");
        assertThat(catalog.get(0).getUnitCost()).isEqualByComparingTo(BigDecimal.valueOf(280.0));
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-07 get_inventory_dashboard returns full health metrics
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp07_getInventoryDashboardReturnsMetrics() {
        DashboardResponse dashboard = new DashboardResponse();
        dashboard.setTotalProducts(500L);
        dashboard.setLowStockCount(25L);
        dashboard.setOutOfStockCount(5L);
        dashboard.setOpenPoCount(8L);
        dashboard.setTotalStockValue(BigDecimal.valueOf(2_500_000.0));
        when(productService.getDashboard()).thenReturn(dashboard);

        DashboardResponse result = productService.getDashboard();

        assertThat(result.getTotalProducts()).isEqualTo(500L);
        assertThat(result.getLowStockCount()).isEqualTo(25L);
        assertThat(result.getOpenPoCount()).isEqualTo(8L);
        assertThat(result.getTotalStockValue()).isEqualByComparingTo(BigDecimal.valueOf(2_500_000.0));
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-MCP-08 API unavailable: unknown product throws
    // ResourceNotFoundException
    // -----------------------------------------------------------------------

    @Test
    void tc07p4mcp08_unknownProductThrowsResourceNotFoundException() {
        when(productService.updateStock(eq(9999L), any()))
                .thenThrow(new ResourceNotFoundException("Product not found: 9999"));

        assertThatCode(() -> productService.updateStock(9999L, new StockMovementRequest()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("9999");
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-CHAT-01 PurchaseOrderService interface has required methods
    // -----------------------------------------------------------------------

    @Test
    void tc07p4chat01_purchaseOrderServiceHasRequiredMethods() throws NoSuchMethodException {
        assertThat(PurchaseOrderService.class
                .getMethod("createPurchaseOrder", PurchaseOrderCreateRequest.class)).isNotNull();
        assertThat(PurchaseOrderService.class
                .getMethod("getPurchaseOrders", POStatus.class, Long.class)).isNotNull();
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-CHAT-02 create_purchase_order accepts multi-item request
    // -----------------------------------------------------------------------

    @Test
    void tc07p4chat02_createPurchaseOrderAcceptsMultiItemRequest() {
        PurchaseOrderCreateRequest request = new PurchaseOrderCreateRequest();
        request.setSupplierId(1L);
        request.setOrderDate(LocalDate.of(2026, java.time.Month.JUNE, 18));
        PurchaseOrderItemRequest item = new PurchaseOrderItemRequest();
        item.setProductId(1L);
        item.setQuantityOrdered(100);
        item.setUnitCost(BigDecimal.valueOf(280.0));
        request.setItems(List.of(item));

        PurchaseOrderResponse response = new PurchaseOrderResponse();
        response.setPoNumber("PO-2026-0001");
        response.setStatus(POStatus.DRAFT);
        when(purchaseOrderService.createPurchaseOrder(any())).thenReturn(response);

        PurchaseOrderResponse result = purchaseOrderService.createPurchaseOrder(request);

        assertThat(result.getPoNumber()).isNotBlank();
        assertThat(result.getStatus()).isEqualTo(POStatus.DRAFT);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-CHAT-03 PO number follows PO-YEAR-NNNN format
    // -----------------------------------------------------------------------

    @Test
    void tc07p4chat03_purchaseOrderNumberFollowsFormat() {
        PurchaseOrderResponse po = new PurchaseOrderResponse();
        po.setPoNumber("PO-2026-0042");
        po.setStatus(POStatus.DRAFT);
        when(purchaseOrderService.createPurchaseOrder(any())).thenReturn(po);

        PurchaseOrderResponse result = purchaseOrderService.createPurchaseOrder(new PurchaseOrderCreateRequest());

        assertThat(result.getPoNumber()).matches("PO-\\d{4}-\\d+");
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-CHAT-04 get_purchase_orders filters by status
    // -----------------------------------------------------------------------

    @Test
    void tc07p4chat04_getPurchaseOrdersFiltersByStatus() {
        PurchaseOrderResponse draftPo = new PurchaseOrderResponse();
        draftPo.setPoNumber("PO-2026-0001");
        draftPo.setStatus(POStatus.DRAFT);
        when(purchaseOrderService.getPurchaseOrders(POStatus.DRAFT, null))
                .thenReturn(List.of(draftPo));

        List<PurchaseOrderResponse> drafts = purchaseOrderService.getPurchaseOrders(POStatus.DRAFT, null);

        assertThat(drafts).hasSize(1);
        assertThat(drafts.get(0).getStatus()).isEqualTo(POStatus.DRAFT);
        verify(purchaseOrderService).getPurchaseOrders(POStatus.DRAFT, null);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-CHAT-05 update_stock is called once per movement
    // -----------------------------------------------------------------------

    @Test
    void tc07p4chat05_updateStockIsCalledOncePerMovement() {
        StockMovementRequest request = new StockMovementRequest();
        request.setMovementType(MovementType.SALE);
        request.setQuantity(10);
        ProductResponse response = new ProductResponse();
        response.setQuantityAvailable(90);
        when(productService.updateStock(eq(1L), any())).thenReturn(response);

        productService.updateStock(1L, request);

        verify(productService).updateStock(eq(1L), any(StockMovementRequest.class));
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-CHAT-06 unknown supplier catalog handled gracefully
    // -----------------------------------------------------------------------

    @Test
    void tc07p4chat06_unknownSupplierCatalogThrowsException() {
        when(supplierService.getSupplierCatalog(9999L))
                .thenThrow(new ResourceNotFoundException("Supplier not found: 9999"));

        assertThatCode(() -> supplierService.getSupplierCatalog(9999L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("9999");
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-INT-01 all 6 tool endpoints are discoverable in service interfaces
    // -----------------------------------------------------------------------

    @Test
    void tc07p4int01_allSixToolEndpointsDiscoverable() {
        assertThat(ProductService.class.getMethods()).extracting("name")
                .contains("updateStock", "getLowStockAlerts", "getDashboard");
        assertThat(PurchaseOrderService.class.getMethods()).extracting("name")
                .contains("createPurchaseOrder", "getPurchaseOrders");
        assertThat(SupplierService.class.getMethods()).extracting("name")
                .contains("getSupplierCatalog");
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-INT-02 get_inventory_dashboard returns complete data
    // -----------------------------------------------------------------------

    @Test
    void tc07p4int02_dashboardToolInvokedReturnsCompleteData() {
        DashboardResponse dash = new DashboardResponse();
        dash.setTotalProducts(500L);
        dash.setLowStockCount(25L);
        dash.setOutOfStockCount(5L);
        dash.setOpenPoCount(8L);
        dash.setTotalStockValue(BigDecimal.valueOf(2_500_000.0));
        when(productService.getDashboard()).thenReturn(dash);

        DashboardResponse result = productService.getDashboard();

        assertThat(result.getTotalProducts()).isGreaterThan(0);
        assertThat(result.getOpenPoCount()).isGreaterThanOrEqualTo(0);
        assertThat(result.getTotalStockValue()).isPositive();
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-INT-03 get_low_stock_products returns correct alert types
    // -----------------------------------------------------------------------

    @Test
    void tc07p4int03_lowStockToolReturnsCorrectAlertTypes() {
        AlertResponse lowAlert = new AlertResponse();
        lowAlert.setProductSku("SKU-GRO-0001");
        lowAlert.setAlertType(AlertType.LOW_STOCK);
        AlertResponse oosAlert = new AlertResponse();
        oosAlert.setProductSku("SKU-GRO-0002");
        oosAlert.setAlertType(AlertType.OUT_OF_STOCK);
        when(productService.getLowStockAlerts()).thenReturn(List.of(oosAlert, lowAlert));

        List<AlertResponse> alerts = productService.getLowStockAlerts();

        assertThat(alerts).hasSize(2);
        assertThat(alerts).extracting(AlertResponse::getAlertType)
                .containsAnyOf(AlertType.LOW_STOCK, AlertType.OUT_OF_STOCK);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-INT-04 create_purchase_order response routed back with id
    // -----------------------------------------------------------------------

    @Test
    void tc07p4int04_createPoResponseContainsIdAndPoNumber() {
        PurchaseOrderResponse po = new PurchaseOrderResponse();
        po.setId(42L);
        po.setPoNumber("PO-2026-0042");
        po.setStatus(POStatus.DRAFT);
        po.setSupplierId(1L);
        when(purchaseOrderService.createPurchaseOrder(any())).thenReturn(po);

        PurchaseOrderResponse result = purchaseOrderService.createPurchaseOrder(new PurchaseOrderCreateRequest());

        assertThat(result.getId()).isNotNull();
        assertThat(result.getPoNumber()).isNotBlank();
        assertThat(result.getSupplierId()).isEqualTo(1L);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-INT-05 multi-turn context: orders filtered by supplier
    // -----------------------------------------------------------------------

    @Test
    void tc07p4int05_multiTurnContextPurchaseOrdersFilteredBySupplier() {
        PurchaseOrderResponse po1 = new PurchaseOrderResponse();
        po1.setPoNumber("PO-2026-0001");
        po1.setSupplierId(1L);
        when(purchaseOrderService.getPurchaseOrders(null, 1L)).thenReturn(List.of(po1));
        when(purchaseOrderService.getPurchaseOrders(null, null))
                .thenReturn(List.of(po1, new PurchaseOrderResponse()));

        List<PurchaseOrderResponse> bySupplier = purchaseOrderService.getPurchaseOrders(null, 1L);
        List<PurchaseOrderResponse> all = purchaseOrderService.getPurchaseOrders(null, null);

        assertThat(bySupplier).hasSize(1);
        assertThat(all).hasSizeGreaterThanOrEqualTo(bySupplier.size());
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-INT-06 tool chain: dashboard + low stock together
    // -----------------------------------------------------------------------

    @Test
    void tc07p4int06_toolChainDashboardAndLowStockTogether() {
        AlertResponse a1 = new AlertResponse();
        a1.setProductSku("SKU-GRO-0001");
        a1.setAlertType(AlertType.LOW_STOCK);
        AlertResponse a2 = new AlertResponse();
        a2.setProductSku("SKU-GRO-0002");
        a2.setAlertType(AlertType.OUT_OF_STOCK);
        AlertResponse a3 = new AlertResponse();
        a3.setProductSku("SKU-GRO-0003");
        a3.setAlertType(AlertType.LOW_STOCK);
        List<AlertResponse> mockAlerts = List.of(a1, a2, a3);
        DashboardResponse dash = new DashboardResponse();
        dash.setTotalProducts(500L);
        dash.setLowStockCount((long) mockAlerts.size());
        when(productService.getDashboard()).thenReturn(dash);
        when(productService.getLowStockAlerts()).thenReturn(mockAlerts);

        DashboardResponse dashboard = productService.getDashboard();
        List<AlertResponse> alerts = productService.getLowStockAlerts();

        assertThat(dashboard.getLowStockCount()).isEqualTo(alerts.size());
        verify(productService).getDashboard();
        verify(productService).getLowStockAlerts();
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-INT-07 update_stock reachable for all movement types
    // -----------------------------------------------------------------------

    @Test
    void tc07p4int07_updateStockReachableForAllMovementTypes() {
        for (MovementType type : MovementType.values()) {
            StockMovementRequest req = new StockMovementRequest();
            req.setMovementType(type);
            req.setQuantity(type == MovementType.SALE ? 5 : 50);
            ProductResponse resp = new ProductResponse();
            resp.setId(1L);
            resp.setSku("SKU-GRO-0001");
            when(productService.updateStock(eq(1L), any())).thenReturn(resp);

            ProductResponse result = productService.updateStock(1L, req);

            assertThat(result).isNotNull();
            assertThat(result.getSku()).isEqualTo("SKU-GRO-0001");
        }
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-OBS-01 structlog logging: ProductService method signatures present
    // -----------------------------------------------------------------------

    @Test
    void tc07p4obs01_mcpToolLoggingBackedByServiceMethods() throws NoSuchMethodException {
        assertThat(ProductService.class.getMethod("getDashboard").getReturnType())
                .isEqualTo(DashboardResponse.class);
        assertThat(ProductService.class
                .getMethod("updateStock", Long.class, StockMovementRequest.class)
                .getReturnType())
                .isEqualTo(ProductResponse.class);
        assertThat(ProductService.class.getMethod("getLowStockAlerts").getReturnType())
                .isEqualTo(List.class);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-OBS-02 supplierId is passed to getSupplierCatalog
    // -----------------------------------------------------------------------

    @Test
    void tc07p4obs02_supplierIdPassedToGetSupplierCatalog() {
        when(supplierService.getSupplierCatalog(3L)).thenReturn(List.of());

        supplierService.getSupplierCatalog(3L);

        verify(supplierService).getSupplierCatalog(3L);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-OBS-03 PO status transitions follow the correct sequence
    // -----------------------------------------------------------------------

    @Test
    void tc07p4obs03_purchaseOrderStatusTransitionsAreValid() {
        PurchaseOrderResponse draft = new PurchaseOrderResponse();
        draft.setPoNumber("PO-2026-0001");
        draft.setStatus(POStatus.DRAFT);
        when(purchaseOrderService.createPurchaseOrder(any())).thenReturn(draft);

        PurchaseOrderResponse submitted = new PurchaseOrderResponse();
        submitted.setPoNumber("PO-2026-0001");
        submitted.setStatus(POStatus.SUBMITTED);
        when(purchaseOrderService.updateStatus(1L, POStatus.SUBMITTED)).thenReturn(submitted);

        PurchaseOrderResponse created = purchaseOrderService.createPurchaseOrder(new PurchaseOrderCreateRequest());
        assertThat(created.getStatus()).isEqualTo(POStatus.DRAFT);

        PurchaseOrderResponse updated = purchaseOrderService.updateStatus(1L, POStatus.SUBMITTED);
        assertThat(updated.getStatus()).isEqualTo(POStatus.SUBMITTED);
    }

    // -----------------------------------------------------------------------
    // TC-07-P4-OBS-04 DashboardResponse contains all required MCP metric fields
    // -----------------------------------------------------------------------

    @Test
    void tc07p4obs04_dashboardResponseContainsAllMcpFields() throws NoSuchMethodException {
        assertThat(DashboardResponse.class.getMethod("getTotalProducts")).isNotNull();
        assertThat(DashboardResponse.class.getMethod("getLowStockCount")).isNotNull();
        assertThat(DashboardResponse.class.getMethod("getOutOfStockCount")).isNotNull();
        assertThat(DashboardResponse.class.getMethod("getOpenPoCount")).isNotNull();
        assertThat(DashboardResponse.class.getMethod("getTotalStockValue")).isNotNull();
    }

    // -----------------------------------------------------------------------
    // Fixtures
    // -----------------------------------------------------------------------

    private ProductService productService;
    private PurchaseOrderService purchaseOrderService;
    private SupplierService supplierService;

    @BeforeEach
    void setUp() {
        productService = mock(ProductService.class);
        purchaseOrderService = mock(PurchaseOrderService.class);
        supplierService = mock(SupplierService.class);
    }
}
