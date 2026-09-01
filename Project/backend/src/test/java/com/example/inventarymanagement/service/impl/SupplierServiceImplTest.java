package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.SupplierCatalogItemResponse;
import com.example.inventarymanagement.dto.SupplierCreateRequest;
import com.example.inventarymanagement.dto.SupplierResponse;
import com.example.inventarymanagement.dto.SupplierUpdateRequest;
import com.example.inventarymanagement.entity.Product;
import com.example.inventarymanagement.entity.Supplier;
import com.example.inventarymanagement.exception.BusinessRuleException;
import com.example.inventarymanagement.exception.DuplicateResourceException;
import com.example.inventarymanagement.exception.ResourceNotFoundException;
import com.example.inventarymanagement.repository.ProductRepository;
import com.example.inventarymanagement.repository.PurchaseOrderRepository;
import com.example.inventarymanagement.repository.SupplierRepository;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupplierServiceImplTest {

    @Mock
    private SupplierRepository supplierRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;

    @InjectMocks
    private SupplierServiceImpl supplierService;

    @Test
    void createSupplier_newCode_returnsCreatedSupplier() {
        when(supplierRepository.findBySupplierCode("SUP-001")).thenReturn(Optional.empty());

        Supplier saved = buildSupplier(1L, "Supplier One", "SUP-001");
        when(supplierRepository.save(any(Supplier.class))).thenReturn(saved);

        SupplierCreateRequest request = new SupplierCreateRequest();
        request.setName("Supplier One");
        request.setSupplierCode("SUP-001");
        request.setContactEmail("sup@example.com");
        request.setPaymentTermsDays(30);
        request.setLeadTimeDays(7);

        SupplierResponse response = supplierService.createSupplier(request);

        assertThat(response.getId()).isEqualTo(1L);
        assertThat(response.getSupplierCode()).isEqualTo("SUP-001");
        assertThat(response.getActive()).isTrue();
    }

    @Test
    void createSupplier_duplicateCode_throwsDuplicateResourceException() {
        when(supplierRepository.findBySupplierCode("SUP-DUP"))
                .thenReturn(Optional.of(buildSupplier(2L, "Existing", "SUP-DUP")));

        SupplierCreateRequest request = new SupplierCreateRequest();
        request.setName("Another");
        request.setSupplierCode("SUP-DUP");

        assertThatThrownBy(() -> supplierService.createSupplier(request))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("SUP-DUP");
    }

    @Test
    void getSuppliers_returnsAllSuppliers() {
        when(supplierRepository.findAll())
                .thenReturn(List.of(buildSupplier(1L, "A", "SUP-A"), buildSupplier(2L, "B", "SUP-B")));

        List<SupplierResponse> result = supplierService.getSuppliers();

        assertThat(result).hasSize(2);
    }

    @Test
    void getSupplier_existingId_returnsSupplier() {
        when(supplierRepository.findById(5L)).thenReturn(Optional.of(buildSupplier(5L, "Sup Five", "SUP-005")));

        SupplierResponse response = supplierService.getSupplier(5L);

        assertThat(response.getId()).isEqualTo(5L);
        assertThat(response.getName()).isEqualTo("Sup Five");
    }

    @Test
    void getSupplier_notFound_throwsResourceNotFoundException() {
        when(supplierRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> supplierService.getSupplier(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void deleteSupplier_withProducts_throwsBusinessRuleException() {
        when(supplierRepository.findById(1L)).thenReturn(Optional.of(buildSupplier(1L, "X", "SUP-X")));
        when(productRepository.existsBySupplierId(1L)).thenReturn(true);

        assertThatThrownBy(() -> supplierService.deleteSupplier(1L))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void deleteSupplier_withOrders_throwsBusinessRuleException() {
        when(supplierRepository.findById(2L)).thenReturn(Optional.of(buildSupplier(2L, "Y", "SUP-Y")));
        when(productRepository.existsBySupplierId(2L)).thenReturn(false);
        when(purchaseOrderRepository.existsBySupplierId(2L)).thenReturn(true);

        assertThatThrownBy(() -> supplierService.deleteSupplier(2L))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void updateSupplier_notFound_throwsResourceNotFoundException() {
        when(supplierRepository.findById(88L)).thenReturn(Optional.empty());

        SupplierUpdateRequest request = new SupplierUpdateRequest();
        request.setName("Updated");
        request.setSupplierCode("SUP-UPD");

        assertThatThrownBy(() -> supplierService.updateSupplier(88L, request))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateSupplier_success_returnsUpdatedSupplier() {
        Supplier existing = buildSupplier(3L, "Old Name", "SUP-003");
        when(supplierRepository.findById(3L)).thenReturn(Optional.of(existing));
        when(supplierRepository.findBySupplierCode("SUP-003")).thenReturn(Optional.of(existing));
        when(supplierRepository.save(any(Supplier.class))).thenReturn(existing);

        SupplierUpdateRequest request = new SupplierUpdateRequest();
        request.setName("New Name");
        request.setSupplierCode("SUP-003");
        request.setContactEmail("new@test.com");
        request.setPaymentTermsDays(45);
        request.setLeadTimeDays(14);
        request.setActive(true);

        SupplierResponse response = supplierService.updateSupplier(3L, request);

        assertThat(response).isNotNull();
        verify(supplierRepository).save(existing);
    }

    @Test
    void updateSupplier_codeUsedByOtherSupplier_throwsDuplicateResourceException() {
        Supplier supplier = buildSupplier(3L, "Supplier", "SUP-003");
        Supplier other = buildSupplier(4L, "Other", "SUP-NEW");
        when(supplierRepository.findById(3L)).thenReturn(Optional.of(supplier));
        when(supplierRepository.findBySupplierCode("SUP-NEW")).thenReturn(Optional.of(other));

        SupplierUpdateRequest request = new SupplierUpdateRequest();
        request.setName("Supplier");
        request.setSupplierCode("SUP-NEW");
        request.setActive(true);

        assertThatThrownBy(() -> supplierService.updateSupplier(3L, request))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("SUP-NEW");
    }

    @Test
    void deleteSupplier_noLinkedEntities_deletesSuccessfully() {
        Supplier supplier = buildSupplier(5L, "Delete Me", "SUP-DEL");
        when(supplierRepository.findById(5L)).thenReturn(Optional.of(supplier));
        when(productRepository.existsBySupplierId(5L)).thenReturn(false);
        when(purchaseOrderRepository.existsBySupplierId(5L)).thenReturn(false);

        supplierService.deleteSupplier(5L);

        verify(supplierRepository).delete(supplier);
    }

    @Test
    void deleteSupplier_notFound_throwsResourceNotFoundException() {
        when(supplierRepository.findById(77L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> supplierService.deleteSupplier(77L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getSupplierCatalog_returnsProductsForSupplier() {
        Supplier supplier = buildSupplier(1L, "Supplier", "SUP-001");
        Product product = new Product();
        product.setId(10L);
        product.setSku("SKU-ELEC-0001");
        product.setName("Widget");
        product.setCostPrice(BigDecimal.valueOf(25.0));

        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier));
        when(productRepository.findBySupplierId(1L)).thenReturn(List.of(product));

        List<SupplierCatalogItemResponse> result = supplierService.getSupplierCatalog(1L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getProductId()).isEqualTo(10L);
        assertThat(result.get(0).getSku()).isEqualTo("SKU-ELEC-0001");
        assertThat(result.get(0).getName()).isEqualTo("Widget");
        assertThat(result.get(0).getUnitCost()).isEqualByComparingTo(BigDecimal.valueOf(25.0));
    }

    @Test
    void getSupplierCatalog_supplierNotFound_throwsResourceNotFoundException() {
        when(supplierRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> supplierService.getSupplierCatalog(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private Supplier buildSupplier(Long id, String name, String code) {
        Supplier supplier = new Supplier();
        supplier.setId(id);
        supplier.setName(name);
        supplier.setSupplierCode(code);
        supplier.setActive(true);
        supplier.setPaymentTermsDays(30);
        supplier.setLeadTimeDays(7);
        return supplier;
    }
}
