package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.DashboardResponse;
import com.example.inventarymanagement.dto.ProductResponse;
import com.example.inventarymanagement.dto.RagAskResponse;
import com.example.inventarymanagement.dto.SupplierCatalogItemResponse;
import com.example.inventarymanagement.dto.SupplierResponse;
import com.example.inventarymanagement.enums.Category;
import com.example.inventarymanagement.service.AgentService;
import com.example.inventarymanagement.service.ProductService;
import com.example.inventarymanagement.service.RagService;
import com.example.inventarymanagement.service.SupplierService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phase 3 inventory agent — routes questions to all 5 Phase-3 tools.
 *
 * Tool mapping:
 * get_low_stock_alerts -> isLowStockQuestion
 * get_product_stock -> isProductStockQuestion
 * get_supplier_catalog -> isSupplierQuestion
 * get_dashboard_stats -> isDashboardQuestion
 * search_inventory_policy-> handlePolicy (RAG fallback)
 */
@Service
public class AgentServiceImpl implements AgentService {

    private static final Logger logger = LoggerFactory.getLogger(AgentServiceImpl.class);

    private static final String TOOL_LOW_STOCK = "get_low_stock_alerts";
    private static final String TOOL_PRODUCT = "get_product_stock";
    private static final String TOOL_SUPPLIER = "get_supplier_catalog";
    private static final String TOOL_DASHBOARD = "get_dashboard_stats";
    private static final String TOOL_POLICY = "search_inventory_policy";
    private static final String SUPPLIERS_ROUTE = "/suppliers";
    private static final String INVENTORY_TERM = "inventory";
    private static final String PRODUCT_COUNT_SUFFIX = " product";
    private static final String TOOL_ERROR_LOG = "agent.tool_error tool={} reason={}";
    private static final String[] PRODUCT_FILLER_PREFIXES = {
            "the product ", "the item ", "an item ", "products ", "product ",
            "items ", "item ", "the ", "an ", "a "
    };

    // Matches SKU-XXX-NNNN format anywhere in the question
    private static final Pattern SKU_PATTERN = Pattern.compile("SKU-[A-Z]{2,5}-\\d{4}", Pattern.CASE_INSENSITIVE);

    // Prefixes used to extract product name from natural-language questions
    private static final String[] PRODUCT_NAME_TRIGGERS = {
            "availability of ", "stock of ", "stock for ", "stock level for ",
            "stock level of ", "available for ", "how much ", "how many ",
            "quantity of ", "quantity for ", "units of ", "current stock of ",
            "current availability of ", "for product ", "for the product ",
            "of product ", "the product ", "product called ", "item called ",
            "item named ", "named ", "called "
    };

    private static final String[] SUPPLIER_NAME_TRIGGERS = {
            "who supplies ", "supplier for ", "supplier of ", "supplies ", "who sells ",
            "supplier providing ", "source of ", "source for ", "sourced from ",
            "vendor for ", "vendor of ", "procure ", "buy ", "purchase "
    };

    private final ProductService productService;
    private final SupplierService supplierService;
    private final RagService ragService;

    public AgentServiceImpl(ProductService productService,
            SupplierService supplierService,
            RagService ragService) {
        this.productService = productService;
        this.supplierService = supplierService;
        this.ragService = ragService;
    }

    @Override
    public RagAskResponse ask(String question) {
        if (question == null || question.isBlank()) {
            return new RagAskResponse(
                    "Please ask a question about inventory, stock levels, or procurement policy.");
        }

        String q = question.toLowerCase();
        logger.info("agent.ask poc_id=POC-07 question_len={}", question.length());

        if (isSupplierQuestion(q)) {
            return handleSupplierCatalog(question);
        }
        if (isProductStockQuestion(q)) {
            return handleProductStock(question);
        }
        if (isDashboardQuestion(q)) {
            return handleDashboard(question);
        }
        if (isLowStockQuestion(q)) {
            return handleLowStock(question, extractCategory(q));
        }
        return handlePolicy(question);
    }

    // ------------------------------------------------------------------
    // Question classifiers (order: most-specific first)
    // ------------------------------------------------------------------

    private boolean isSupplierQuestion(String q) {
        return q.contains("who supplies") || q.contains("who sells")
                || q.contains("supplier for") || q.contains("supplier of")
                || q.contains("which supplier") || q.contains("source of")
                || q.contains("source for") || q.contains("sourced from")
                || q.contains("vendor for") || q.contains("vendor of")
                || q.startsWith("supplier") || q.contains("supply the product")
                || q.contains("supplies the product") || q.contains("provides the product")
                || q.contains("supplier catalog") || q.contains("supplier's catalog")
                || q.contains("catalog for supplier") || q.contains("catalog of supplier");
    }

    private boolean isProductStockQuestion(String q) {
        boolean hasTrigger = q.contains("availability of") || q.contains("available for")
                || q.contains("stock of") || q.contains("stock for")
                || q.contains("stock level") || q.contains("current stock")
                || q.contains("current availability") || q.contains("quantity of")
                || q.contains("quantity for") || q.contains("on hand")
                || q.contains("in stock") || q.contains("units of")
                || q.contains("how many units") || q.contains("kg do we have")
                || q.contains("pieces do we have") || q.contains("do we have of")
                || SKU_PATTERN.matcher(q).find();

        // Must also look like a single-product query, not a "list all" query
        boolean notListQuery = !q.contains("which products") && !q.contains("what products")
                && !q.contains("list products") && !q.contains("all products");
        return hasTrigger && notListQuery;
    }

    private boolean isLowStockQuestion(String q) {
        return q.contains("below reorder") || q.contains("under reorder")
                || q.contains("need reorder") || q.contains("need restocking")
                || q.contains("needs restocking") || q.contains("needs reorder")
                || q.contains("low stock") || q.contains("low inventory")
                || q.contains("out of stock") || q.contains("restock")
                || q.contains("which products") || q.contains("what products")
                || q.contains("which items") || q.contains("what items")
                || q.contains("products need") || q.contains("items need")
                || q.contains("need to order") || q.contains("need to reorder")
                || q.contains("products are below") || q.contains("items are below")
                || (q.contains("alert") && !q.contains("when") && !q.contains("how"))
                || q.contains("show me products") || q.contains("list products");
    }

    private boolean isDashboardQuestion(String q) {
        return q.contains("total value") || q.contains("inventory value")
                || q.contains("stock value") || q.contains("total stock value")
                || q.contains("total inventory") || q.contains("inventory worth")
                || (q.contains("how much") && q.contains(INVENTORY_TERM))
                || (q.contains("how much") && q.contains("stock"))
                || (q.contains("overall") && q.contains(INVENTORY_TERM))
                || (q.contains("summary") && q.contains(INVENTORY_TERM))
                || (q.contains("dashboard") && !q.contains("policy") && !q.contains("rule"))
                || q.contains("open po") || q.contains("open purchase order")
                || q.contains("how many product") || q.contains("total product")
                || q.contains("how many low") || q.contains("how many out of stock");
    }

    // ------------------------------------------------------------------
    // Helpers for extracting product name / SKU from question text
    // ------------------------------------------------------------------

    private String extractProductName(String question) {
        String q = question.toLowerCase();

        // Try SKU pattern first (most reliable)
        Matcher skuMatcher = SKU_PATTERN.matcher(question.toUpperCase());
        if (skuMatcher.find()) {
            return skuMatcher.group();
        }

        // Try prefix-based extraction
        for (String trigger : PRODUCT_NAME_TRIGGERS) {
            int idx = q.indexOf(trigger);
            if (idx >= 0) {
                String after = question.substring(idx + trigger.length()).trim();
                return cleanExtractedName(after);
            }
        }
        return null;
    }

    private String extractProductNameForSupplier(String question) {
        String q = question.toLowerCase();

        // Try SKU pattern
        Matcher m = SKU_PATTERN.matcher(question.toUpperCase());
        if (m.find())
            return m.group();

        // Try supplier-specific triggers
        for (String trigger : SUPPLIER_NAME_TRIGGERS) {
            int idx = q.indexOf(trigger);
            if (idx >= 0) {
                String after = question.substring(idx + trigger.length()).trim();
                return cleanExtractedName(after);
            }
        }

        // Fall back to generic product name extraction
        return extractProductName(question);
    }

    /**
     * Remove trailing punctuation and common filler words from an extracted product
     * name.
     */
    private String cleanExtractedName(String raw) {
        if (raw == null || raw.isBlank())
            return null;
        String cleaned = removeTrailingPunctuation(raw).trim();
        cleaned = removeLeadingProductFiller(cleaned);
        int end = cleaned.indexOf('\n');
        if (end > 0)
            cleaned = cleaned.substring(0, end).trim();
        return cleaned.isBlank() ? null : cleaned;
    }

    private String removeTrailingPunctuation(String value) {
        int end = value.length();
        while (end > 0 && "?!.,;:".indexOf(value.charAt(end - 1)) >= 0) {
            end--;
        }
        return value.substring(0, end);
    }

    private String removeLeadingProductFiller(String value) {
        String lowercaseValue = value.toLowerCase();
        for (String prefix : PRODUCT_FILLER_PREFIXES) {
            if (lowercaseValue.startsWith(prefix)) {
                return value.substring(prefix.length()).trim();
            }
        }
        return value;
    }

    /** Find the best matching product from a list by name substring or SKU. */
    private ProductResponse findProduct(List<ProductResponse> all, String searchTerm) {
        if (searchTerm == null || searchTerm.isBlank())
            return null;
        String term = searchTerm.toLowerCase();

        // 1. Exact SKU match
        for (ProductResponse p : all) {
            if (term.equalsIgnoreCase(p.getSku()))
                return p;
        }
        // 2. Name contains whole search term
        for (ProductResponse p : all) {
            if (p.getName() != null && p.getName().toLowerCase().contains(term))
                return p;
        }
        // 3. All significant words appear in name
        String[] words = term.split("\\s+");
        for (ProductResponse p : all) {
            if (p.getName() == null)
                continue;
            String name = p.getName().toLowerCase();
            boolean allMatch = true;
            for (String word : words) {
                if (word.length() > 2 && !name.contains(word)) {
                    allMatch = false;
                    break;
                }
            }
            if (allMatch)
                return p;
        }
        return null;
    }

    private Category extractCategory(String q) {
        if (q.contains("grocery") || q.contains("food") || q.contains("produce")) {
            return Category.GROCERY;
        }
        if (q.contains("electronic") || q.contains("electronics")) {
            return Category.ELECTRONICS;
        }
        if (q.contains("clothing") || q.contains("apparel") || q.contains("clothes")) {
            return Category.CLOTHING;
        }
        if (q.contains("household")) {
            return Category.HOUSEHOLD;
        }
        if (q.contains("personal care") || q.contains("personal_care")) {
            return Category.PERSONAL_CARE;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Tool handlers
    // ------------------------------------------------------------------

    /**
     * Tool: get_product_stock — look up a specific product's stock by name or SKU.
     */
    private RagAskResponse handleProductStock(String question) {
        try {
            String searchTerm = extractProductName(question);
            List<ProductResponse> all = productService.getProducts(null, null);
            ProductResponse product = findProduct(all, searchTerm);

            String answer;
            if (product == null) {
                String hint = searchTerm != null ? " for '" + searchTerm + "'" : "";
                answer = "I could not find a matching product" + hint + " in the inventory. "
                        + "Please use the exact product name or SKU (format: SKU-GRO-0001).";
            } else {
                answer = formatProductStockAnswer(product);
            }

            logger.info("agent.tool poc_id=POC-07 tool={} search={} found={}",
                    TOOL_PRODUCT, searchTerm, product != null);
            return new RagAskResponse(answer, List.of(), false, "/products");
        } catch (Exception ex) {
            logger.warn(TOOL_ERROR_LOG, TOOL_PRODUCT, ex.getMessage());
            return handlePolicy(question);
        }
    }

    /**
     * Tool: get_supplier_catalog — find who supplies a product and what they carry.
     */
    private RagAskResponse handleSupplierCatalog(String question) {
        try {
            String searchTerm = extractProductNameForSupplier(question);

            // Case 1: question is about a specific product's supplier
            if (searchTerm != null && !searchTerm.isBlank()) {
                List<ProductResponse> all = productService.getProducts(null, null);
                ProductResponse product = findProduct(all, searchTerm);

                if (product == null) {
                    String answer = "I could not find product '" + searchTerm + "' in the catalog. "
                            + "Please use the exact product name or SKU.";
                    return new RagAskResponse(answer, List.of(), false, SUPPLIERS_ROUTE);
                }

                // Get the supplier's full catalog
                Long supplierId = product.getSupplierId();
                String supplierName = product.getSupplierName() != null
                        ? product.getSupplierName()
                        : "Supplier #" + supplierId;

                if (supplierId == null) {
                    String answer = "Product " + product.getName()
                            + " (" + product.getSku() + ") has no supplier assigned in the system.";
                    return new RagAskResponse(answer, List.of(), false, SUPPLIERS_ROUTE);
                }

                List<SupplierCatalogItemResponse> catalog = supplierService.getSupplierCatalog(supplierId);
                String answer = formatSupplierCatalogAnswer(product, supplierName, catalog);
                logger.info("agent.tool poc_id=POC-07 tool={} product={} supplier={}",
                        TOOL_SUPPLIER, product.getSku(), supplierName);
                return new RagAskResponse(answer, List.of(), false, SUPPLIERS_ROUTE);
            }

            // Case 2: general supplier catalog question — list all suppliers
            List<SupplierResponse> suppliers = supplierService.getSuppliers();
            String answer = formatAllSuppliersAnswer(suppliers);
            logger.info("agent.tool poc_id=POC-07 tool={} mode=list_all", TOOL_SUPPLIER);
            return new RagAskResponse(answer, List.of(), false, SUPPLIERS_ROUTE);

        } catch (Exception ex) {
            logger.warn(TOOL_ERROR_LOG, TOOL_SUPPLIER, ex.getMessage());
            return handlePolicy(question);
        }
    }

    private RagAskResponse handleLowStock(String question, Category category) {
        try {
            List<ProductResponse> products = productService.getProducts(category, true);
            String answer = formatLowStockAnswer(products, category);
            logger.info("agent.tool poc_id=POC-07 tool={} category={} results={}",
                    TOOL_LOW_STOCK, category, products.size());
            return new RagAskResponse(answer, List.of(), false, "/alerts");
        } catch (Exception ex) {
            logger.warn(TOOL_ERROR_LOG, TOOL_LOW_STOCK, ex.getMessage());
            return handlePolicy(question);
        }
    }

    private RagAskResponse handleDashboard(String question) {
        try {
            DashboardResponse dash = productService.getDashboard();
            String answer = formatDashboardAnswer(dash);
            logger.info("agent.tool poc_id=POC-07 tool={} total_products={}",
                    TOOL_DASHBOARD, dash.getTotalProducts());
            return new RagAskResponse(answer, List.of(), false, "/dashboard");
        } catch (Exception ex) {
            logger.warn(TOOL_ERROR_LOG, TOOL_DASHBOARD, ex.getMessage());
            return handlePolicy(question);
        }
    }

    private RagAskResponse handlePolicy(String question) {
        try {
            logger.info("agent.tool poc_id=POC-07 tool={}", TOOL_POLICY);
            RagAskResponse result = ragService.ask(question);
            return result != null ? result
                    : new RagAskResponse("I don't have that information in the inventory manual.");
        } catch (Exception ex) {
            logger.warn("agent.rag_error reason={}", ex.getMessage());
            return new RagAskResponse(
                    "I couldn't retrieve an answer right now. "
                            + "The knowledge base may be starting up. Please try again.");
        }
    }

    // ------------------------------------------------------------------
    // Answer formatters
    // ------------------------------------------------------------------

    private String formatProductStockAnswer(ProductResponse p) {
        int available = p.getQuantityAvailable() != null ? p.getQuantityAvailable() : 0;
        int onHand = p.getQuantityOnHand() != null ? p.getQuantityOnHand() : 0;
        int reserved = p.getQuantityReserved() != null ? p.getQuantityReserved() : 0;
        int reorderPt = p.getReorderPoint() != null ? p.getReorderPoint() : 0;
        int reorderQty = p.getReorderQuantity() != null ? p.getReorderQuantity() : 0;
        String uom = p.getUnitOfMeasure() != null ? p.getUnitOfMeasure() : "units";

        StringBuilder sb = new StringBuilder();
        sb.append("Stock details for ").append(p.getName())
                .append(" (").append(p.getSku()).append("):\n\n");
        sb.append("• On hand:        ").append(onHand).append(" ").append(uom).append("\n");
        sb.append("• Available:      ").append(available).append(" ").append(uom).append("\n");
        sb.append("• Reserved:       ").append(reserved).append(" ").append(uom).append("\n");
        sb.append("• Reorder point:  ").append(reorderPt).append(" ").append(uom).append("\n");
        sb.append("• Reorder qty:    ").append(reorderQty).append(" ").append(uom).append("\n");
        if (p.getSupplierName() != null) {
            sb.append("• Supplier:       ").append(p.getSupplierName()).append("\n");
        }

        if (available == 0) {
            sb.append("\n⚠ OUT OF STOCK — immediate procurement action required.");
        } else if (available <= reorderPt) {
            sb.append("\n⚠ BELOW REORDER POINT — raise a purchase order soon.");
        } else {
            sb.append("\n✓ Stock is at a healthy level.");
        }
        return sb.toString();
    }

    private String formatSupplierCatalogAnswer(ProductResponse product,
            String supplierName,
            List<SupplierCatalogItemResponse> catalog) {
        StringBuilder sb = new StringBuilder();
        sb.append(product.getName()).append(" (").append(product.getSku())
                .append(") is supplied by ").append(supplierName).append(".\n\n");

        if (catalog == null || catalog.isEmpty()) {
            sb.append("No catalog items found for this supplier.");
            return sb.toString();
        }

        sb.append(supplierName).append(" also carries ").append(catalog.size())
                .append(PRODUCT_COUNT_SUFFIX).append(catalog.size() == 1 ? "" : "s").append(":\n\n");

        int shown = 0;
        for (SupplierCatalogItemResponse item : catalog) {
            if (shown++ >= 15) {
                sb.append("  ... and more.\n");
                break;
            }
            sb.append("• ").append(item.getSku()).append(": ").append(item.getName());
            if (item.getUnitCost() != null) {
                sb.append(" — \u20b9").append(String.format("%,.2f", item.getUnitCost()));
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }

    private String formatAllSuppliersAnswer(List<SupplierResponse> suppliers) {
        if (suppliers == null || suppliers.isEmpty()) {
            return "No suppliers are currently registered in the system.";
        }
        StringBuilder sb = new StringBuilder(suppliers.size() + " supplier")
                .append(suppliers.size() == 1 ? "" : "s").append(" registered:\n\n");
        for (SupplierResponse s : suppliers) {
            String name = s.getName() != null ? s.getName() : "Unknown Supplier";
            String code = s.getSupplierCode() != null ? s.getSupplierCode() : "N/A";
            sb.append("• ").append(name).append(" (").append(code).append(")");
            if (!Boolean.TRUE.equals(s.getActive()))
                sb.append(" [inactive]");
            sb.append("\n");
        }
        return sb.toString().trim();
    }

    private String formatLowStockAnswer(List<ProductResponse> products, Category category) {
        String cat = category != null ? category.name().replace("_", " ") + " " : "";
        if (products.isEmpty()) {
            return "Good news — no " + cat.toLowerCase()
                    + "products are currently below their reorder point. All stock levels are healthy.";
        }
        long oos = products.stream()
                .filter(p -> p.getQuantityAvailable() != null && p.getQuantityAvailable() == 0)
                .count();

        StringBuilder sb = new StringBuilder();
        sb.append(products.size()).append(" ").append(cat).append("product")
                .append(products.size() == 1 ? " is" : "s are")
                .append(" below their reorder point");
        if (oos > 0)
            sb.append(" (").append(oos).append(" out of stock — urgent)");
        sb.append(":\n\n");

        for (ProductResponse p : products) {
            sb.append("• ").append(p.getSku()).append(": ").append(p.getName()).append("\n");
            int av = p.getQuantityAvailable() != null ? p.getQuantityAvailable() : 0;
            int rp = p.getReorderPoint() != null ? p.getReorderPoint() : 0;
            String u = p.getUnitOfMeasure() != null ? p.getUnitOfMeasure() : "units";
            if (av == 0) {
                sb.append("  \u26a0 OUT OF STOCK — immediate action required\n");
            } else {
                sb.append("  Available: ").append(av).append(" ").append(u)
                        .append(" | Reorder point: ").append(rp).append(" ").append(u)
                        .append(" | Deficit: ").append(Math.max(0, rp - av)).append(" ").append(u).append("\n");
            }
            if (p.getReorderQuantity() != null) {
                sb.append("  Suggested order qty: ").append(p.getReorderQuantity())
                        .append(" ").append(u).append("\n");
            }
        }
        return sb.toString().trim();
    }

    private String formatDashboardAnswer(DashboardResponse dash) {
        StringBuilder sb = new StringBuilder("Current inventory summary:\n\n");
        sb.append("• Total products: ").append(dash.getTotalProducts()).append("\n");
        if (dash.getLowStockCount() > 0) {
            sb.append("• Low stock alerts: ").append(dash.getLowStockCount())
                    .append(PRODUCT_COUNT_SUFFIX).append(dash.getLowStockCount() == 1 ? "" : "s")
                    .append(" need attention\n");
        } else {
            sb.append("• Low stock alerts: None — all stock levels healthy\n");
        }
        if (dash.getOutOfStockCount() > 0) {
            sb.append("• Out of stock: ").append(dash.getOutOfStockCount())
                    .append(PRODUCT_COUNT_SUFFIX).append(dash.getOutOfStockCount() == 1 ? "" : "s")
                    .append(" — immediate restocking required\n");
        } else {
            sb.append("• Out of stock: None\n");
        }
        sb.append("• Open purchase orders: ").append(dash.getOpenPoCount()).append("\n");
        if (dash.getTotalStockValue() != null) {
            sb.append("• Total stock value: \u20b9")
                    .append(String.format("%,.2f", dash.getTotalStockValue()));
        }
        return sb.toString().trim();
    }
}
