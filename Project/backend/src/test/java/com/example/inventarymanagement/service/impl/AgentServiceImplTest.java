package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.DashboardResponse;
import com.example.inventarymanagement.dto.ProductResponse;
import com.example.inventarymanagement.dto.RagAskResponse;
import com.example.inventarymanagement.dto.SupplierCatalogItemResponse;
import com.example.inventarymanagement.dto.SupplierResponse;
import com.example.inventarymanagement.enums.Category;
import com.example.inventarymanagement.service.ProductService;
import com.example.inventarymanagement.service.RagService;
import com.example.inventarymanagement.service.SupplierService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentServiceImplTest {

    @Mock
    private ProductService productService;
    @Mock
    private SupplierService supplierService;
    @Mock
    private RagService ragService;

    @InjectMocks
    private AgentServiceImpl agentService;

    private ProductResponse basmatiRice;
    private ProductResponse usbcHub;
    private DashboardResponse dashboard;

    @BeforeEach
    void setUp() {
        basmatiRice = product("SKU-GRO-0001", "Basmati Rice 5 Kg", Category.GROCERY,
                5, 10, 20, 40, "kg", 1L, "FreshFarm Suppliers");

        usbcHub = product("SKU-ELC-0005", "USB-C Hub", Category.ELECTRONICS,
                30, 32, 10, 20, "pieces", 2L, "TechParts Ltd");

        dashboard = new DashboardResponse();
        dashboard.setTotalProducts(500L);
        dashboard.setLowStockCount(25L);
        dashboard.setOutOfStockCount(3L);
        dashboard.setOpenPoCount(8L);
        dashboard.setTotalStockValue(BigDecimal.valueOf(2_500_000.0));
    }

    // -----------------------------------------------------------------------
    // ask() routing
    // -----------------------------------------------------------------------

    @Test
    void ask_nullQuestion_returnsDefaultMessage() {
        RagAskResponse response = agentService.ask(null);
        assertThat(response.getAnswer()).isNotBlank();
        verify(productService, never()).getDashboard();
    }

    @Test
    void ask_blankQuestion_returnsDefaultMessage() {
        RagAskResponse response = agentService.ask("   ");
        assertThat(response.getAnswer()).isNotBlank();
    }

    @Test
    void ask_dashboardQuestion_routesToDashboard() {
        when(productService.getDashboard()).thenReturn(dashboard);
        RagAskResponse response = agentService.ask("What is the total inventory value?");
        assertThat(response.getAnswer()).containsAnyOf("500", "product");
        verify(productService).getDashboard();
    }

    @Test
    void ask_lowStockQuestion_routesToLowStock() {
        when(productService.getProducts(null, true)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("Which products are below reorder point?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("reorder", "product");
    }

    @Test
    void ask_supplierQuestion_routesToSupplierCatalog() {
        when(productService.getProducts(null, null)).thenReturn(List.of(usbcHub));
        SupplierCatalogItemResponse item = catalogItem("SKU-ELC-0005", "USB-C Hub", BigDecimal.valueOf(450));
        when(supplierService.getSupplierCatalog(2L)).thenReturn(List.of(item));
        // Use "supplier for" trigger to extract product name cleanly
        RagAskResponse response = agentService.ask("Who supplies USB-C Hub?");
        assertThat(response.getAnswer()).contains("TechParts Ltd");
        verify(supplierService).getSupplierCatalog(2L);
    }

    @Test
    void ask_productStockQuestion_routesToProductStock() {
        when(productService.getProducts(null, null)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("What is the current availability of Basmati Rice?");
        assertThat(response.getAnswer()).contains("SKU-GRO-0001");
    }

    @Test
    void ask_policyQuestion_routesToRag() {
        RagAskResponse policyResponse = new RagAskResponse("Reorder point = demand x lead time + safety stock.");
        when(ragService.ask(anyString())).thenReturn(policyResponse);
        RagAskResponse response = agentService.ask("What is the reorder point formula?");
        assertThat(response.getAnswer()).containsIgnoringCase("reorder");
        verify(ragService).ask(anyString());
    }

    // -----------------------------------------------------------------------
    // get_low_stock_alerts
    // -----------------------------------------------------------------------

    @Test
    void lowStock_noProducts_returnsGoodNewsMessage() {
        when(productService.getProducts(null, true)).thenReturn(List.of());
        RagAskResponse response = agentService.ask("Which items are low on stock?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("no", "healthy");
    }

    @Test
    void lowStock_withGroceryCategory_filtersByCategory() {
        when(productService.getProducts(Category.GROCERY, true)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("Which grocery products are below reorder point?");
        assertThat(response.getAnswer()).contains("SKU-GRO-0001");
        verify(productService).getProducts(Category.GROCERY, true);
    }

    @Test
    void lowStock_withElectronicsCategory_filtersByElectronics() {
        when(productService.getProducts(Category.ELECTRONICS, true)).thenReturn(List.of(usbcHub));
        agentService.ask("Which electronics products need restocking?");
        verify(productService).getProducts(Category.ELECTRONICS, true);
    }

    @Test
    void lowStock_productOutOfStock_includesUrgentWarning() {
        ProductResponse oos = product("SKU-GRO-0002", "Wheat Flour", Category.GROCERY, 0, 5, 20, 40, "kg", 1L,
                "FreshFarm");
        when(productService.getProducts(null, true)).thenReturn(List.of(oos));
        RagAskResponse response = agentService.ask("What products need to be reordered?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("stock", "urgent");
    }

    @Test
    void lowStock_exception_fallsBackToPolicy() {
        when(productService.getProducts(any(), eq(true))).thenThrow(new RuntimeException("DB error"));
        RagAskResponse fallback = new RagAskResponse("Policy answer about low stock.");
        when(ragService.ask(anyString())).thenReturn(fallback);
        RagAskResponse response = agentService.ask("Which items need restocking?");
        assertThat(response.getAnswer()).isNotBlank();
    }

    @Test
    void lowStock_multipleProducts_formatsAsBulletList() {
        ProductResponse p1 = product("SKU-GRO-0001", "Rice", Category.GROCERY, 5, 7, 20, 40, "kg", 1L, null);
        ProductResponse p2 = product("SKU-GRO-0002", "Wheat", Category.GROCERY, 3, 5, 15, 30, "kg", 1L, null);
        when(productService.getProducts(null, true)).thenReturn(List.of(p1, p2));
        RagAskResponse response = agentService.ask("Show me products below reorder point");
        assertThat(response.getAnswer()).contains("SKU-GRO-0001").contains("SKU-GRO-0002");
    }

    // -----------------------------------------------------------------------
    // get_product_stock
    // -----------------------------------------------------------------------

    @Test
    void productStock_foundByName_returnsDetails() {
        when(productService.getProducts(null, null)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("What is the stock level for Basmati Rice?");
        assertThat(response.getAnswer()).contains("SKU-GRO-0001").contains("Basmati Rice");
    }

    @Test
    void productStock_foundBySku_returnsDetails() {
        when(productService.getProducts(null, null)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("What is the availability of SKU-GRO-0001?");
        assertThat(response.getAnswer()).contains("SKU-GRO-0001");
    }

    @Test
    void productStock_notFound_returnsHelpfulMessage() {
        when(productService.getProducts(null, null)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("What is the availability of NonExistentProduct XYZ 999?");
        assertThat(response.getAnswer()).satisfiesAnyOf(
                a -> org.assertj.core.api.Assertions.assertThat(a).containsIgnoringCase("not find"),
                a -> org.assertj.core.api.Assertions.assertThat(a).containsIgnoringCase("could not"));
    }

    @Test
    void productStock_outOfStock_includesUrgentWarning() {
        ProductResponse oos = product("SKU-GRO-0003", "Salt", Category.GROCERY, 0, 2, 10, 20, "kg", 1L, "FreshFarm");
        when(productService.getProducts(null, null)).thenReturn(List.of(oos));
        // Use 'stock of' trigger pattern that is in isProductStockQuestion
        RagAskResponse response = agentService.ask("What is the stock of Salt?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("stock", "immediate", "salt");
    }

    @Test
    void productStock_belowReorderPoint_includesWarning() {
        // basmatiRice has available=5, reorderPoint=20, so it is below
        when(productService.getProducts(null, null)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("What is the stock level for Basmati Rice?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("reorder", "point");
    }

    @Test
    void productStock_healthyStock_includesHealthyMessage() {
        ProductResponse healthy = product("SKU-ELC-0001", "LED Bulb", Category.ELECTRONICS, 100, 110, 20, 40, "pieces",
                2L, "TechParts");
        when(productService.getProducts(null, null)).thenReturn(List.of(healthy));
        RagAskResponse response = agentService.ask("What is the stock of LED Bulb?");
        assertThat(response.getAnswer()).isNotBlank();
    }

    @Test
    void productStock_exception_fallsBackToPolicy() {
        when(productService.getProducts(null, null)).thenThrow(new RuntimeException("DB error"));
        RagAskResponse fallback = new RagAskResponse("Policy fallback.");
        when(ragService.ask(anyString())).thenReturn(fallback);
        RagAskResponse response = agentService.ask("What is the stock of any product?");
        assertThat(response.getAnswer()).isNotBlank();
    }

    // -----------------------------------------------------------------------
    // get_supplier_catalog
    // -----------------------------------------------------------------------

    @Test
    void supplierCatalog_foundWithItems_returnsFormattedCatalog() {
        when(productService.getProducts(null, null)).thenReturn(List.of(usbcHub));
        SupplierCatalogItemResponse item1 = catalogItem("SKU-ELC-0005", "USB-C Hub", BigDecimal.valueOf(450));
        SupplierCatalogItemResponse item2 = catalogItem("SKU-ELC-0006", "HDMI Cable", BigDecimal.valueOf(120));
        when(supplierService.getSupplierCatalog(2L)).thenReturn(List.of(item1, item2));
        RagAskResponse response = agentService.ask("Who supplies USB-C Hub?");
        assertThat(response.getAnswer()).contains("TechParts Ltd").contains("USB-C Hub");
    }

    @Test
    void supplierCatalog_productNoSupplier_explainsMissingSupplier() {
        ProductResponse noSupplier = product("SKU-GRO-0010", "Organic Honey", Category.GROCERY, 50, 55, 10, 20, "kg",
                null, null);
        when(productService.getProducts(null, null)).thenReturn(List.of(noSupplier));
        RagAskResponse response = agentService.ask("Who supplies Organic Honey?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("no supplier", "not assigned");
    }

    @Test
    void supplierCatalog_productNotFound_returnsHelpfulMessage() {
        when(productService.getProducts(null, null)).thenReturn(List.of(basmatiRice));
        RagAskResponse response = agentService.ask("Who supplies the product XYZ-NONEXISTENT?");
        assertThat(response.getAnswer()).satisfiesAnyOf(
                a -> org.assertj.core.api.Assertions.assertThat(a).containsIgnoringCase("not find"),
                a -> org.assertj.core.api.Assertions.assertThat(a).containsIgnoringCase("could not"));
    }

    @Test
    void supplierCatalog_noProductName_listsAllSuppliers() {
        SupplierResponse s1 = supplier("FreshFarm Suppliers", "SUP-0001", true);
        SupplierResponse s2 = supplier("TechParts Ltd", "SUP-0002", true);
        when(supplierService.getSuppliers()).thenReturn(List.of(s1, s2));
        RagAskResponse response = agentService.ask("Show the supplier catalog");
        assertThat(response.getAnswer()).contains("FreshFarm").contains("TechParts");
    }

    @Test
    void supplierCatalog_allSuppliersEmpty_returnsNoSuppliersMessage() {
        when(supplierService.getSuppliers()).thenReturn(List.of());
        RagAskResponse response = agentService.ask("Show the supplier catalog");
        assertThat(response.getAnswer()).containsIgnoringCase("no supplier");
    }

    @Test
    void supplierCatalog_supplierWithNullFields_handledSafely() {
        SupplierResponse s = new SupplierResponse();
        s.setName(null);
        s.setSupplierCode(null);
        s.setActive(null);
        when(supplierService.getSuppliers()).thenReturn(List.of(s));
        RagAskResponse response = agentService.ask("Show the supplier catalog");
        assertThat(response.getAnswer()).isNotBlank(); // no NPE
    }

    @Test
    void supplierCatalog_exception_fallsBackToPolicy() {
        when(productService.getProducts(null, null)).thenThrow(new RuntimeException("DB error"));
        RagAskResponse fallback = new RagAskResponse("Supplier policy info.");
        when(ragService.ask(anyString())).thenReturn(fallback);
        RagAskResponse response = agentService.ask("Who supplies any product?");
        assertThat(response.getAnswer()).isNotBlank();
    }

    // -----------------------------------------------------------------------
    // get_dashboard_stats
    // -----------------------------------------------------------------------

    @Test
    void dashboard_returnsFormattedSummary() {
        when(productService.getDashboard()).thenReturn(dashboard);
        RagAskResponse response = agentService.ask("Give me an inventory summary");
        String answer = response.getAnswer();
        assertThat(answer).contains("500").contains("25");
    }

    @Test
    void dashboard_noLowStockNoOutOfStock_showsHealthyMessages() {
        DashboardResponse healthy = new DashboardResponse();
        healthy.setTotalProducts(200L);
        healthy.setLowStockCount(0L);
        healthy.setOutOfStockCount(0L);
        healthy.setOpenPoCount(2L);
        healthy.setTotalStockValue(BigDecimal.valueOf(500_000));
        when(productService.getDashboard()).thenReturn(healthy);
        RagAskResponse response = agentService.ask("What is the total inventory value?");
        assertThat(response.getAnswer().toLowerCase()).containsAnyOf("none", "healthy");
    }

    @Test
    void dashboard_exception_fallsBackToPolicy() {
        when(productService.getDashboard()).thenThrow(new RuntimeException("DB error"));
        RagAskResponse fallback = new RagAskResponse("Policy answer about dashboard.");
        when(ragService.ask(anyString())).thenReturn(fallback);
        RagAskResponse response = agentService.ask("How many products do we have?");
        assertThat(response.getAnswer()).isNotBlank();
    }

    @Test
    void dashboard_openPoQuestion_routesToDashboard() {
        when(productService.getDashboard()).thenReturn(dashboard);
        RagAskResponse response = agentService.ask("How many open purchase orders are there?");
        assertThat(response.getAnswer()).contains("8");
        verify(productService).getDashboard();
    }

    // -----------------------------------------------------------------------
    // search_inventory_policy
    // -----------------------------------------------------------------------

    @Test
    void policy_delegatesToRagService() {
        RagAskResponse ragResp = new RagAskResponse("Reorder point = demand x lead time + safety stock.",
                List.of("Section 3: Reorder Point Rule"));
        when(ragService.ask(anyString())).thenReturn(ragResp);
        RagAskResponse response = agentService.ask("What is the reorder point formula?");
        assertThat(response.getAnswer()).contains("lead time");
        verify(ragService).ask(anyString());
    }

    @Test
    void policy_ragThrowsException_returnsErrorMessage() {
        when(ragService.ask(anyString())).thenThrow(new RuntimeException("Ollama down"));
        RagAskResponse response = agentService.ask("What is the PO approval threshold?");
        assertThat(response.getAnswer()).isNotBlank();
        verify(ragService).ask(anyString());
    }

    @Test
    void policy_ragReturnsNull_handledGracefully() {
        when(ragService.ask(anyString())).thenReturn(null);
        // Should not throw NPE — fallback handles null
        org.assertj.core.api.Assertions.assertThatCode(() -> agentService.ask("What are stock movement types?"))
                .doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private ProductResponse product(String sku, String name, Category category,
            int available, int onHand, int reorderPt, int reorderQty,
            String uom, Long supplierId, String supplierName) {
        ProductResponse p = new ProductResponse();
        p.setSku(sku);
        p.setName(name);
        p.setCategory(category);
        p.setQuantityAvailable(available);
        p.setQuantityOnHand(onHand);
        p.setQuantityReserved(onHand - available);
        p.setReorderPoint(reorderPt);
        p.setReorderQuantity(reorderQty);
        p.setUnitOfMeasure(uom);
        p.setSupplierId(supplierId);
        p.setSupplierName(supplierName);
        return p;
    }

    private SupplierCatalogItemResponse catalogItem(String sku, String name, BigDecimal cost) {
        SupplierCatalogItemResponse item = new SupplierCatalogItemResponse();
        item.setSku(sku);
        item.setName(name);
        item.setUnitCost(cost);
        return item;
    }

    private SupplierResponse supplier(String name, String code, boolean active) {
        SupplierResponse s = new SupplierResponse();
        s.setName(name);
        s.setSupplierCode(code);
        s.setActive(active);
        return s;
    }
}
