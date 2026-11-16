package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.product.entity.ProductEntity;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CAT-01 y CAT-02. Un visitante sin sesion puede cargar los filtros del
 * catalogo y ver las variantes de un producto. La gestion sigue protegida.
 */
class PublicCatalogIntegrationTest extends AbstractHttpIntegrationTest {

    @Test
    void visitor_canLoadFilterOptions_withOnlyIdAndName() throws Exception {
        ProductVariantEntity variant = createVariant(3);
        ProductEntity product = productOf(variant);

        for (String resource : List.of("categories", "brands", "suppliers")) {
            String body = mockMvc.perform(get("/api/catalog/" + resource))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            List<Map<String, Object>> options = JsonPath.read(body, "$");

            assertThat(options).isNotEmpty();
            // Ni contacto de proveedor ni ningun otro dato de gestion.
            assertThat(options).allSatisfy(option ->
                    assertThat(option.keySet()).containsExactlyInAnyOrder("externalId", "name"));
        }

        String suppliers = mockMvc.perform(get("/api/catalog/suppliers"))
                .andReturn().getResponse().getContentAsString();
        List<String> supplierIds = JsonPath.read(suppliers, "$[*].externalId");
        assertThat(supplierIds).contains(product.getSupplier().getExternalId().toString());

        String categories = mockMvc.perform(get("/api/catalog/categories"))
                .andReturn().getResponse().getContentAsString();
        List<String> categoryNames = JsonPath.read(categories, "$[*].name");
        assertThat(categoryNames).contains(product.getCategory().getName());
    }

    @Test
    void visitor_doesNotSeeInactiveOptions() throws Exception {
        ProductVariantEntity variant = createVariant(3);
        ProductEntity product = productOf(variant);

        transaction().executeWithoutResult(status -> {
            categoryRepository.findById(product.getCategory().getId()).orElseThrow().setActive(false);
            brandRepository.findById(product.getBrand().getId()).orElseThrow().setActive(false);
            supplierRepository.findById(product.getSupplier().getId()).orElseThrow().setActive(false);
        });

        assertThat(idsOf("categories")).doesNotContain(product.getCategory().getExternalId().toString());
        assertThat(idsOf("brands")).doesNotContain(product.getBrand().getExternalId().toString());
        assertThat(idsOf("suppliers")).doesNotContain(product.getSupplier().getExternalId().toString());
    }

    @Test
    void visitor_canSeeTheActiveVariantsOfAProduct() throws Exception {
        ProductVariantEntity active = createVariant(3);
        ProductEntity product = productOf(active);

        transaction().executeWithoutResult(status ->
                productVariantRepository.save(ProductVariantEntity.builder()
                        .attribute("Deshabilitada")
                        .price(new BigDecimal("50.00"))
                        .stock(9)
                        .active(false)
                        .product(productRepository.getReferenceById(product.getId()))
                        .build()));

        mockMvc.perform(get("/api/catalog/products/{id}/variants", product.getExternalId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].externalId").value(active.getExternalId().toString()))
                .andExpect(jsonPath("$[0].attribute").value("750 ml"))
                .andExpect(jsonPath("$[0].price").value(100.00))
                .andExpect(jsonPath("$[0].stock").value(3))
                .andExpect(jsonPath("$[0].active").value(true));
    }

    @Test
    void visitor_gets404ForTheVariantsOfAnInactiveOrUnknownProduct() throws Exception {
        ProductVariantEntity variant = createVariant(3);
        ProductEntity product = productOf(variant);

        transaction().executeWithoutResult(status ->
                productRepository.findById(product.getId()).orElseThrow().setActive(false));

        mockMvc.perform(get("/api/catalog/products/{id}/variants", product.getExternalId()))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/catalog/products/{id}/variants", java.util.UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void managementEndpoints_remainProtected() throws Exception {
        for (String path : List.of(
                "/api/categories", "/api/brands", "/api/suppliers",
                "/api/product-variants/search", "/api/categories/inactive")) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }

        // Un cliente sigue sin poder listar proveedores con sus datos de contacto.
        String customer = registerCustomer();
        mockMvc.perform(get("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isForbidden());
    }

    @Test
    void catalog_isAlsoAvailableForLoggedInUsers() throws Exception {
        createVariant(1);
        String customer = registerCustomer();

        mockMvc.perform(get("/api/catalog/suppliers").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isOk());
    }

    private List<String> idsOf(String resource) throws Exception {
        String body = mockMvc.perform(get("/api/catalog/" + resource))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        return JsonPath.read(body, "$[*].externalId");
    }

    /** Producto de la variante, con sus relaciones ya cargadas. */
    private ProductEntity productOf(ProductVariantEntity variant) {
        return transaction().execute(status -> {
            ProductEntity product = productVariantRepository.findById(variant.getId()).orElseThrow().getProduct();
            product.getCategory().getName();
            product.getBrand().getName();
            product.getSupplier().getName();
            return product;
        });
    }
}
