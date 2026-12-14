package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.brand.entity.BrandEntity;
import com.utn.vinoteca.features.category.entity.CategoryEntity;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.supplier.entity.SupplierEntity;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Catalogo, productos de gestion y stock: filtros y orden aplicados en la base antes de paginar. */
class ListingPaginationIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private CategoryEntity reds;
    private CategoryEntity whites;
    private BrandEntity north;
    private BrandEntity south;
    private SupplierEntity supplier;
    private String tag;

    /** Cada prueba usa su categoria, marcas y proveedor: asi no ve datos de otras. */
    @BeforeEach
    void createCatalog() {
        tag = shortId();
        transaction().executeWithoutResult(status -> {
            reds = categoryRepository.save(CategoryEntity.builder().name("Tintos " + tag).active(true).build());
            whites = categoryRepository.save(CategoryEntity.builder().name("Blancos " + tag).active(true).build());
            north = brandRepository.save(BrandEntity.builder().name("Norte " + tag).active(true).build());
            south = brandRepository.save(BrandEntity.builder().name("Sur " + tag).active(true).build());
            supplier = supplierRepository.save(
                    SupplierEntity.builder().name("Bodega " + tag).contact("c").active(true).build());
        });

        // nombre, categoria, marca, activo, variantes (precio, stock, activa)
        product("Alfa", reds, north, true, variant("300", 5, true));
        product("Beta", reds, south, true, variant("100", 0, true));
        // "desde" 500: la barata no tiene stock. Dos variantes: no debe repetirse.
        product("Delta", whites, north, true, variant("50", 0, true), variant("500", 20, true));
        product("Eco", whites, south, true, variant("200", 15, true), variant("1", 9, false));
        product("Gama", reds, north, true, variant("200", 30, true));
        product("Sin variantes", reds, north, true);
        product("Retirado", reds, north, false, variant("900", 3, true));
    }

    @Test
    void catalog_ordersBeforePaging_withStockAlwaysFirst() throws Exception {
        assertThat(allPages("")).containsExactly("Alfa", "Delta", "Eco", "Gama", "Beta");
        assertThat(allPages("&order=name-desc")).containsExactly("Gama", "Eco", "Delta", "Alfa", "Beta");
        assertThat(allPages("&order=price-asc")).containsExactly("Eco", "Gama", "Alfa", "Delta", "Beta");
        assertThat(allPages("&order=price-desc")).containsExactly("Delta", "Alfa", "Eco", "Gama", "Beta");

        String middle = catalog("&size=2&page=1");
        assertPage(middle, 1, 2, 5, 3);
        assertThat(names(middle)).containsExactly("Eco", "Gama");
        String last = catalog("&size=2&page=2");
        assertThat(names(last)).containsExactly("Beta");
        assertThat(names(catalog("&size=2&page=7"))).isEmpty();
        assertPage(catalog("&size=5000"), 0, 100, 5, 1);
    }

    @Test
    void catalog_combinesFilters_andTheTotalMatches() throws Exception {
        // El precio del rango es el "desde" de la tarjeta (Delta vale 500, no 50).
        assertThat(names(catalog("&minPrice=200&maxPrice=300"))).containsExactly("Alfa", "Eco", "Gama");
        assertThat(names(catalog("&maxPrice=150"))).containsExactly("Beta");
        assertThat(names(catalog("&inStock=true"))).containsExactly("Alfa", "Delta", "Eco", "Gama");
        assertThat(names(catalog("&brandId=" + north.getExternalId()))).containsExactly("Alfa", "Delta", "Gama");

        String combined = catalog("&brandId=" + north.getExternalId() + "&inStock=true&minPrice=250&order=price-desc&size=1");
        assertPage(combined, 0, 1, 2, 2);
        assertThat(names(combined)).containsExactly("Delta");

        // Una sola categoria, y busqueda por nombre combinada.
        assertThat(names(body(null, "/api/catalog/products?categoryId=" + whites.getExternalId())))
                .containsExactly("Delta", "Eco");
        assertThat(names(catalog("&name=ga"))).containsExactly("Gama");
        assertPage(catalog("&name=no-existe"), 0, 12, 0, 0);
    }

    @Test
    void catalog_canBeAskedForSomeProducts_asTheOfferPagesDo() throws Exception {
        List<String> ids = JsonPath.read(catalog("&name=ta"), "$.content[*].externalId");

        assertThat(names(body(null, "/api/catalog/products?size=100&ids=" + String.join(",", ids))))
                .containsExactly("Delta", "Beta");
    }

    @Test
    void catalog_doesNotRunOneQueryPerProduct() throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        assertThat(names(catalog(""))).hasSize(5);

        // Pagina, total y un lote por relacion (categoria, marca, proveedor, variantes, imagenes).
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(7);
        statistics.setStatisticsEnabled(false);
    }

    @Test
    void managementProducts_filterByStateAndSort_withoutHidingProductsWithoutVariants() throws Exception {
        String admin = adminToken();
        String base = "/api/products/search?supplierId=" + supplier.getExternalId();

        assertThat(names(body(admin, base))).containsExactly("Alfa", "Beta", "Delta", "Eco", "Gama", "Sin variantes");
        // En gestion el stock no cambia el orden, y lo que no tiene precio va al final.
        assertThat(names(body(admin, base + "&order=price-asc")))
                .containsExactly("Beta", "Eco", "Gama", "Alfa", "Delta", "Sin variantes");
        assertThat(names(body(admin, base + "&order=price-desc")))
                .containsExactly("Delta", "Alfa", "Eco", "Gama", "Beta", "Sin variantes");
        String last = body(admin, base + "&size=4&page=1&order=name-desc");
        assertPage(last, 1, 4, 6, 2);
        assertThat(names(last)).containsExactly("Beta", "Alfa");
        assertThat(names(body(admin, base + "&categoryId=" + reds.getExternalId() + "&brandId=" + north.getExternalId())))
                .containsExactly("Alfa", "Gama", "Sin variantes");

        String inactive = "/api/products/inactive?supplierId=" + supplier.getExternalId();
        assertThat(names(body(admin, inactive))).containsExactly("Retirado");
        mockMvc.perform(get(inactive)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(inactive).header(HttpHeaders.AUTHORIZATION, bearer(registerCustomer())))
                .andExpect(status().isForbidden());
    }

    @Test
    void stock_putsLowStockFirst_filtersAndCounts() throws Exception {
        String admin = adminToken();
        String base = "/api/product-variants/stock?supplierId=" + supplier.getExternalId();

        // Activas: Beta 0, Delta(50) 0, Retirado 3, Alfa 5 son stock bajo; Eco 15, Delta 20, Gama 30.
        String all = body(admin, base);
        assertThat(stockRows(all)).containsExactly(
                "Beta 0", "Delta 0", "Retirado 3", "Alfa 5", "Eco 15", "Delta 20", "Gama 30");
        assertPage(all, 0, 20, 7, 1);
        assertThat(stockRows(body(admin, base + "&sort=desc"))).containsExactly(
                "Alfa 5", "Retirado 3", "Beta 0", "Delta 0", "Gama 30", "Delta 20", "Eco 15");

        String middle = body(admin, base + "&size=3&page=1");
        assertPage(middle, 1, 3, 7, 3);
        assertThat(stockRows(middle)).containsExactly("Alfa 5", "Eco 15", "Delta 20");
        assertThat(stockRows(body(admin, base + "&size=3&page=2"))).containsExactly("Gama 30");

        // Los totales generales no dependen de los filtros.
        String filtered = body(admin, base + "&search=gam&categoryId=" + reds.getExternalId());
        assertThat(stockRows(filtered)).containsExactly("Gama 30");
        assertThat(JsonPath.<Integer>read(filtered, "$.totalVariants")).isGreaterThanOrEqualTo(7);
        assertThat(JsonPath.<Integer>read(filtered, "$.lowStockCount")).isGreaterThanOrEqualTo(4);
        assertThat(stockRows(body(admin, base + "&brandId=" + south.getExternalId()))).containsExactly("Beta 0", "Eco 15");
        assertPage(body(admin, base + "&search=%25"), 0, 20, 0, 0);

        String id = JsonPath.read(filtered, "$.content[0].variant.externalId");
        assertThat(stockRows(body(admin, base + "&id=" + id.substring(4, 20).toUpperCase())))
                .containsExactly("Gama 30");

        mockMvc.perform(get(base).header(HttpHeaders.AUTHORIZATION, bearer(registerCustomer())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(base)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------- ayudas

    private ProductVariantEntity variant(String price, int stock, boolean active) {
        return ProductVariantEntity.builder().attribute("750 ml").price(new BigDecimal(price)).stock(stock)
                .active(active).build();
    }

    private void product(String name, CategoryEntity category, BrandEntity brand, boolean active,
                         ProductVariantEntity... variants) {
        transaction().executeWithoutResult(status -> {
            ProductEntity product = productRepository.save(ProductEntity.builder().name(name).active(active)
                    .supplier(supplier).category(category).brand(brand).build());
            for (ProductVariantEntity variant : variants) {
                variant.setProduct(product);
                productVariantRepository.save(variant);
            }
        });
    }

    private String catalog(String query) throws Exception {
        return body(null, "/api/catalog/products?supplierId=" + supplier.getExternalId() + query);
    }

    private List<String> allPages(String query) throws Exception {
        List<String> names = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            names.addAll(names(catalog(query + "&size=2&page=" + page)));
        }
        return names;
    }

    private String body(String token, String url) throws Exception {
        var request = get(java.net.URI.create(url));
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        }
        return mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static List<String> names(String body) {
        return JsonPath.read(body, "$.content[*].name");
    }

    private static List<String> stockRows(String body) {
        List<String> names = JsonPath.read(body, "$.content[*].variant.productName");
        List<Integer> stock = JsonPath.read(body, "$.content[*].variant.stock");
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            rows.add(names.get(i) + " " + stock.get(i));
        }
        return rows;
    }

    private static void assertPage(String body, int number, int size, int totalElements, int totalPages) {
        assertThat(JsonPath.<Integer>read(body, "$.page.number")).isEqualTo(number);
        assertThat(JsonPath.<Integer>read(body, "$.page.size")).isEqualTo(size);
        assertThat(JsonPath.<Integer>read(body, "$.page.totalElements")).isEqualTo(totalElements);
        assertThat(JsonPath.<Integer>read(body, "$.page.totalPages")).isEqualTo(totalPages);
    }
}
