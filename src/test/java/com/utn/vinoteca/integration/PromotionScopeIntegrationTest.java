package com.utn.vinoteca.integration;

import com.utn.vinoteca.features.brand.entity.BrandEntity;
import com.utn.vinoteca.features.category.entity.CategoryEntity;
import com.utn.vinoteca.features.pricing.engine.PriceQuote;
import com.utn.vinoteca.features.pricing.engine.PriceSource;
import com.utn.vinoteca.features.pricing.engine.PromotionRule;
import com.utn.vinoteca.features.pricing.service.PricingService;
import com.utn.vinoteca.features.pricing.service.PromotionSource;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.supplier.entity.SupplierEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 3 (ampliacion): alcances dinamicos. Una promocion puede alcanzar variantes puntuales y productos, categorias y
 * marcas COMPLETOS. Los alcances dinamicos se resuelven al consultar los precios: lo que se crea o se mueve despues
 * entra o sale solo, sin tocar ninguna asociacion.
 */
class PromotionScopeIntegrationTest extends AbstractPromotionIntegrationTest {

    @Autowired
    private PricingService pricingService;

    @Autowired
    private PromotionSource promotionSource;

    private final LocalDateTime start = now().minusHours(1);
    private final LocalDateTime end = now().plusDays(3);

    // ------------------------------------------------------------------ utilidades

    private CategoryEntity category(String name) {
        return transaction().execute(status -> categoryRepository.save(CategoryEntity.builder()
                .name(name + " " + shortId()).active(true).build()));
    }

    private BrandEntity brand(String name) {
        return transaction().execute(status -> brandRepository.save(BrandEntity.builder()
                .name(name + " " + shortId()).active(true).build()));
    }

    private ProductEntity product(CategoryEntity category, BrandEntity brand, boolean active) {
        return transaction().execute(status -> {
            SupplierEntity supplier = supplierRepository.save(SupplierEntity.builder()
                    .name("Prov " + shortId()).contact("c").active(true).build());

            return productRepository.save(ProductEntity.builder().name("Producto " + shortId()).active(active)
                    .supplier(supplier).category(categoryRepository.getReferenceById(category.getId()))
                    .brand(brandRepository.getReferenceById(brand.getId())).build());
        });
    }

    private ProductVariantEntity variantOf(ProductEntity product, String attribute, String price, boolean active) {
        return transaction().execute(status -> productVariantRepository.save(ProductVariantEntity.builder()
                .attribute(attribute).price(new BigDecimal(price)).stock(100).active(active)
                .product(productRepository.getReferenceById(product.getId())).build()));
    }

    /** Un producto con una variante activa. */
    private ProductVariantEntity wineIn(CategoryEntity category, BrandEntity brand, String price) {
        return variantOf(product(category, brand, true), "750 ml", price, true);
    }

    private void moveToCategory(ProductEntity product, CategoryEntity category) {
        transaction().executeWithoutResult(status -> {
            ProductEntity managed = productRepository.findById(product.getId()).orElseThrow();
            managed.setCategory(categoryRepository.getReferenceById(category.getId()));
            productRepository.save(managed);
        });
    }

    private void moveToBrand(ProductEntity product, BrandEntity brand) {
        transaction().executeWithoutResult(status -> {
            ProductEntity managed = productRepository.findById(product.getId()).orElseThrow();
            managed.setBrand(brandRepository.getReferenceById(brand.getId()));
            productRepository.save(managed);
        });
    }

    private PriceQuote quote(ProductVariantEntity variant, int quantity) {
        return transaction().execute(status ->
                pricingService.quote(productVariantRepository.findById(variant.getId()).orElseThrow(), quantity));
    }

    private List<PromotionRule> rulesOf(ProductVariantEntity variant) {
        return transaction().execute(status -> promotionSource
                .promotionsFor(List.of(productVariantRepository.findById(variant.getId()).orElseThrow()), now())
                .getOrDefault(variant.getExternalId(), List.of()));
    }

    private static String scopes(String type, UUID target) {
        return "[{\"type\":\"" + type + "\",\"targetId\":\"" + target + "\"}]";
    }

    /** Crea y activa una promocion con alcances dinamicos y variantes puntuales opcionales. */
    private String live(String admin, String name, String type, String value, Integer buy, Integer pay,
                        String scopes, String variants) throws Exception {
        String body = promotionJson(name, type, value, buy, pay, start, end, null, variants);
        body = body.substring(0, body.length() - 1) + (scopes == null ? "" : ",\"scopes\":" + scopes) + "}";

        String id = createPromotion(admin, body);
        activatePromotion(admin, id);
        return id;
    }

    // ------------------------------------------------------------------ VARIANT

    @Test
    void variantScope_appliesOnlyToTheSelectedVariants_andNeverToOthers() throws Exception {
        String admin = adminToken();
        ProductEntity product = product(category("C"), brand("B"), true);
        ProductVariantEntity selected = variantOf(product, "750 ml", "1000.00", true);
        ProductVariantEntity sibling = variantOf(product, "1 L", "1000.00", true);
        live(admin, "Solo una", "PERCENT_OFF", "20", null, null, null, variantsJson(selected));
        ProductVariantEntity later = variantOf(product, "Magnum", "1000.00", true);

        assertThat(quote(selected, 1).finalTotal()).isEqualByComparingTo("800.00");
        assertThat(quote(sibling, 1).source()).isEqualTo(PriceSource.RETAIL);
        assertThat(quote(later, 1).source()).isEqualTo(PriceSource.RETAIL);
    }

    // ------------------------------------------------------------------ PRODUCT

    @Test
    void productScope_includesAllActiveVariants_andVariantsCreatedLaterAutomatically() throws Exception {
        String admin = adminToken();
        ProductEntity product = product(category("C"), brand("B"), true);
        ProductVariantEntity first = variantOf(product, "750 ml", "1000.00", true);
        ProductVariantEntity inactive = variantOf(product, "375 ml", "500.00", false);
        live(admin, "Producto completo", "PERCENT_OFF", "10", null, null, scopes("PRODUCT", product.getExternalId()), null);

        assertThat(quote(first, 1).finalTotal()).isEqualByComparingTo("900.00");
        assertThat(rulesOf(inactive)).isEmpty();

        // Se crea una variante DESPUES de asociar el producto: recibe la promocion sin tocar nada
        ProductVariantEntity later = variantOf(product, "1.5 L", "2000.00", true);
        assertThat(quote(later, 1).finalTotal()).isEqualByComparingTo("1800.00");

        // Y una variante inactiva que se activa despues tambien entra
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(inactive.getId()).orElseThrow();
            managed.setActive(true);
            productVariantRepository.save(managed);
        });
        assertThat(quote(inactive, 1).finalTotal()).isEqualByComparingTo("450.00");
    }

    @Test
    void productScope_stopsWhenTheProductIsDeactivated() throws Exception {
        String admin = adminToken();
        ProductEntity product = product(category("C"), brand("B"), true);
        ProductVariantEntity variant = variantOf(product, "750 ml", "1000.00", true);
        live(admin, "Producto", "PERCENT_OFF", "10", null, null, scopes("PRODUCT", product.getExternalId()), null);
        assertThat(rulesOf(variant)).hasSize(1);

        transaction().executeWithoutResult(status -> {
            ProductEntity managed = productRepository.findById(product.getId()).orElseThrow();
            managed.setActive(false);
            productRepository.save(managed);
        });

        assertThat(rulesOf(variant)).isEmpty();
    }

    // ------------------------------------------------------------------ CATEGORY

    @Test
    void categoryScope_includesCurrentProducts_newProductsAndExcludesProductsThatLeave() throws Exception {
        String admin = adminToken();
        CategoryEntity wines = category("Vinos");
        CategoryEntity others = category("Otros");
        BrandEntity brand = brand("B");
        ProductVariantEntity inside = wineIn(wines, brand, "1000.00");
        ProductVariantEntity outside = wineIn(others, brand, "1000.00");
        live(admin, "Categoria", "PERCENT_OFF", "25", null, null, scopes("CATEGORY", wines.getExternalId()), null);

        assertThat(quote(inside, 1).finalTotal()).isEqualByComparingTo("750.00");
        assertThat(quote(outside, 1).source()).isEqualTo(PriceSource.RETAIL);

        // Producto NUEVO agregado a la categoria promocionada: entra solo
        ProductEntity newProduct = product(wines, brand, true);
        ProductVariantEntity newVariant = variantOf(newProduct, "750 ml", "2000.00", true);
        assertThat(quote(newVariant, 1).finalTotal()).isEqualByComparingTo("1500.00");

        // Un producto existente que SE MUEVE a la categoria entra...
        ProductEntity movedIn = product(others, brand, true);
        ProductVariantEntity movedInVariant = variantOf(movedIn, "750 ml", "400.00", true);
        assertThat(rulesOf(movedInVariant)).isEmpty();
        moveToCategory(movedIn, wines);
        assertThat(quote(movedInVariant, 1).finalTotal()).isEqualByComparingTo("300.00");

        // ...y uno que DEJA de pertenecer a la categoria sale
        moveToCategory(newProduct, others);
        assertThat(rulesOf(newVariant)).isEmpty();
        assertThat(quote(newVariant, 1).source()).isEqualTo(PriceSource.RETAIL);
    }

    @Test
    void categoryScope_skipsInactiveProductsAndInactiveVariants() throws Exception {
        String admin = adminToken();
        CategoryEntity wines = category("Vinos");
        BrandEntity brand = brand("B");
        ProductEntity inactiveProduct = product(wines, brand, false);
        ProductVariantEntity ofInactiveProduct = variantOf(inactiveProduct, "750 ml", "1000.00", true);
        ProductEntity activeProduct = product(wines, brand, true);
        ProductVariantEntity inactiveVariant = variantOf(activeProduct, "375 ml", "1000.00", false);
        ProductVariantEntity activeVariant = variantOf(activeProduct, "750 ml", "1000.00", true);
        live(admin, "Categoria", "PERCENT_OFF", "10", null, null, scopes("CATEGORY", wines.getExternalId()), null);

        assertThat(rulesOf(ofInactiveProduct)).isEmpty();
        assertThat(rulesOf(inactiveVariant)).isEmpty();
        assertThat(rulesOf(activeVariant)).hasSize(1);
    }

    // ------------------------------------------------------------------ BRAND

    @Test
    void brandScope_includesNewProductsOfTheBrand_andExcludesProductsThatLeaveIt() throws Exception {
        String admin = adminToken();
        BrandEntity promoted = brand("Marca");
        BrandEntity other = brand("Otra");
        CategoryEntity category = category("C");
        ProductVariantEntity inside = wineIn(category, promoted, "1000.00");
        ProductVariantEntity outside = wineIn(category, other, "1000.00");
        live(admin, "Marca", "AMOUNT_OFF", "100", null, null, scopes("BRAND", promoted.getExternalId()), null);

        assertThat(quote(inside, 1).finalTotal()).isEqualByComparingTo("900.00");
        assertThat(quote(outside, 1).source()).isEqualTo(PriceSource.RETAIL);

        ProductEntity newProduct = product(category, promoted, true);
        ProductVariantEntity newVariant = variantOf(newProduct, "750 ml", "500.00", true);
        assertThat(quote(newVariant, 2).finalTotal()).isEqualByComparingTo("800.00");

        moveToBrand(newProduct, other);
        assertThat(rulesOf(newVariant)).isEmpty();
    }

    // ------------------------------------------------------------------ sin duplicados

    @Test
    void aVariantReachedByManyScopesOfTheSamePromotion_countsOnce() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductEntity product = product(category, brand, true);
        ProductVariantEntity variant = variantOf(product, "750 ml", "1000.00", true);

        String all = "[{\"type\":\"PRODUCT\",\"targetId\":\"" + product.getExternalId() + "\"},"
                + "{\"type\":\"CATEGORY\",\"targetId\":\"" + category.getExternalId() + "\"},"
                + "{\"type\":\"BRAND\",\"targetId\":\"" + brand.getExternalId() + "\"}]";
        live(admin, "Todo junto", "PERCENT_OFF", "20", null, null, all, variantsJson(variant));

        assertThat(rulesOf(variant)).hasSize(1);
        PriceQuote quote = quote(variant, 1);
        assertThat(quote.finalTotal()).isEqualByComparingTo("800.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("200.00");
    }

    @Test
    void addingTheSameScopeTwice_storesItOnce() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        String promotion = createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, end, null, null));
        String body = "{\"scopes\":" + scopes("CATEGORY", category.getExternalId()) + "}";

        postJson(admin, "/api/promotions/" + promotion + "/scopes", body).andExpect(status().isOk());
        postJson(admin, "/api/promotions/" + promotion + "/scopes", body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scopes", hasSize(1)));
    }

    // ------------------------------------------------------------------ varias promociones

    @Test
    void aVariantReachedByTwoDifferentPromotions_getsTheBestPrice_withoutStacking() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductVariantEntity variant = wineIn(category, brand, "1000.00");
        live(admin, "Categoria 10", "PERCENT_OFF", "10", null, null, scopes("CATEGORY", category.getExternalId()), null);
        live(admin, "Marca 30", "PERCENT_OFF", "30", null, null, scopes("BRAND", brand.getExternalId()), null);

        assertThat(rulesOf(variant)).hasSize(2);

        PriceQuote quote = quote(variant, 1);
        // 700 (la mejor), no 630 (10% y luego 30%)
        assertThat(quote.finalTotal()).isEqualByComparingTo("700.00");
        assertThat(quote.promotion().name()).isEqualTo("Marca 30");
    }

    @Test
    void tieBetweenScopedPromotions_goesToTheLowestId() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductVariantEntity variant = wineIn(category, brand, "1000.00");
        live(admin, "Primera", "PERCENT_OFF", "20", null, null, scopes("BRAND", brand.getExternalId()), null);
        live(admin, "Segunda", "AMOUNT_OFF", "200", null, null, scopes("CATEGORY", category.getExternalId()), null);

        assertThat(quote(variant, 1).promotion().name()).isEqualTo("Primera");
    }

    @Test
    void wholesaleStillCompetesWithScopedPromotions() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        ProductVariantEntity variant = wineIn(category, brand("B"), "1000.00");
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(variant.getId()).orElseThrow();
            managed.setWholesalePrice(new BigDecimal("600.00"));
            managed.setWholesaleMinQty(5);
            productVariantRepository.save(managed);
        });
        live(admin, "Categoria", "PERCENT_OFF", "30", null, null, scopes("CATEGORY", category.getExternalId()), null);

        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("700.00");
        PriceQuote bulk = quote(variant, 5);
        assertThat(bulk.source()).isEqualTo(PriceSource.WHOLESALE);
        assertThat(bulk.finalTotal()).isEqualByComparingTo("3000.00");
    }

    // ------------------------------------------------------------------ BUY_X_PAY_Y por variante

    @Test
    void buyXPayY_withACategoryScope_stillCountsUnitsOfTheSameVariantOnly() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        ProductEntity product = product(category, brand("B"), true);
        ProductVariantEntity red = variantOf(product, "Tinto", "1000.00", true);
        ProductVariantEntity white = variantOf(product, "Blanco", "1000.00", true);
        live(admin, "3x2", "BUY_X_PAY_Y", null, 3, 2, scopes("CATEGORY", category.getExternalId()), null);

        assertThat(quote(red, 3).finalTotal()).isEqualByComparingTo("2000.00");
        // 2 de una variante + 1 de otra son lineas distintas: ninguna llega a 3
        assertThat(quote(red, 2).finalTotal()).isEqualByComparingTo("2000.00");
        assertThat(quote(white, 1).finalTotal()).isEqualByComparingTo("1000.00");
        assertThat(quote(white, 6).finalTotal()).isEqualByComparingTo("4000.00");
    }

    @Test
    void aPerUnitDiscountEqualToThePrice_isNotAppliedThroughAScope() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductVariantEntity cheap = wineIn(category, brand, "100.00");
        ProductVariantEntity dear = wineIn(category, brand, "1000.00");
        live(admin, "Menos 100", "AMOUNT_OFF", "100", null, null, scopes("CATEGORY", category.getExternalId()), null);

        // En la variante de 100 dejaria el vino gratis: se ignora. En la de 1000 se aplica.
        assertThat(rulesOf(cheap)).isEmpty();
        assertThat(quote(dear, 1).finalTotal()).isEqualByComparingTo("900.00");
    }

    // ------------------------------------------------------------------ vigencia y campanas

    @Test
    void scopedPromotions_followTheSameValidityAndCampaignRules() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        ProductVariantEntity variant = wineIn(category, brand("B"), "1000.00");
        String campaign = createCampaign(admin, "Camp " + shortId(), now().minusDays(1), now().plusDays(5));
        String body = promotionJson("En campana", "PERCENT_OFF", "50", null, null, start, end, campaign, null);
        body = body.substring(0, body.length() - 1) + ",\"scopes\":" + scopes("CATEGORY", category.getExternalId()) + "}";
        activatePromotion(admin, createPromotion(admin, body));

        // Campana sin publicar: no se aplica
        assertThat(rulesOf(variant)).isEmpty();
        activateCampaign(admin, campaign);
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("500.00");

        // Una promocion futura por categoria no se aplica todavia
        CategoryEntity future = category("Futura");
        ProductVariantEntity futureVariant = wineIn(future, brand("B2"), "1000.00");
        String futureBody = promotionJson("Futura", "PERCENT_OFF", "50", null, null, now().plusDays(1), now().plusDays(2), null, null);
        futureBody = futureBody.substring(0, futureBody.length() - 1) + ",\"scopes\":" + scopes("CATEGORY", future.getExternalId()) + "}";
        activatePromotion(admin, createPromotion(admin, futureBody));
        assertThat(rulesOf(futureVariant)).isEmpty();
    }

    // ------------------------------------------------------------------ categoria o marca desactivada

    private void setCategoryActive(CategoryEntity category, boolean active) {
        transaction().executeWithoutResult(status -> {
            CategoryEntity managed = categoryRepository.findById(category.getId()).orElseThrow();
            managed.setActive(active);
            categoryRepository.save(managed);
        });
    }

    private void setBrandActive(BrandEntity brand, boolean active) {
        transaction().executeWithoutResult(status -> {
            BrandEntity managed = brandRepository.findById(brand.getId()).orElseThrow();
            managed.setActive(active);
            brandRepository.save(managed);
        });
    }

    @Test
    void inactiveCategory_stopsThePromotion_andReactivatingItRestoresIt() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        ProductVariantEntity variant = wineIn(category, brand("B"), "1000.00");
        String id = live(admin, "Por categoria", "PERCENT_OFF", "20", null, null, scopes("CATEGORY", category.getExternalId()), null);
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("800.00");

        setCategoryActive(category, false);
        assertThat(rulesOf(variant)).isEmpty();
        assertThat(quote(variant, 1).source()).isEqualTo(PriceSource.RETAIL);
        // Tampoco se muestra al publico
        mockMvc.perform(get("/api/catalog/promotions/variants/" + variant.getExternalId()))
                .andExpect(jsonPath("$", hasSize(0)));

        setCategoryActive(category, true);
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("800.00");

        // Reactivar la categoria no revive una promocion que esta inactiva
        postEmpty(admin, "/api/promotions/" + id + "/deactivate").andExpect(status().isOk());
        setCategoryActive(category, false);
        setCategoryActive(category, true);
        assertThat(rulesOf(variant)).isEmpty();
    }

    @Test
    void inactiveBrand_stopsThePromotion_andReactivatingItRestoresIt() throws Exception {
        String admin = adminToken();
        BrandEntity brand = brand("B");
        ProductVariantEntity variant = wineIn(category("C"), brand, "1000.00");
        live(admin, "Por marca", "AMOUNT_OFF", "100", null, null, scopes("BRAND", brand.getExternalId()), null);
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("900.00");

        setBrandActive(brand, false);
        assertThat(rulesOf(variant)).isEmpty();

        setBrandActive(brand, true);
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("900.00");
    }

    @Test
    void inactiveCategory_onlyAffectsTheScopeThatPointsAtIt() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductEntity product = product(category, brand, true);
        ProductVariantEntity variant = variantOf(product, "750 ml", "1000.00", true);
        ProductVariantEntity other = wineIn(category, brand("Otra"), "1000.00");

        // La promocion alcanza la categoria Y, aparte, el producto: al desactivar la categoria el producto sigue
        String both = "[{\"type\":\"CATEGORY\",\"targetId\":\"" + category.getExternalId() + "\"},"
                + "{\"type\":\"PRODUCT\",\"targetId\":\"" + product.getExternalId() + "\"}]";
        live(admin, "Categoria y producto", "PERCENT_OFF", "10", null, null, both, null);
        // Otra promocion por marca: la categoria inactiva no la afecta
        live(admin, "Por marca", "PERCENT_OFF", "30", null, null, scopes("BRAND", brand.getExternalId()), null);

        setCategoryActive(category, false);

        // La variante del producto conserva las dos (la del producto por su alcance puntual, la de marca por la marca)
        assertThat(rulesOf(variant)).hasSize(2);
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("700.00");
        // La otra variante de la categoria inactiva (marca distinta) ya no recibe nada
        assertThat(rulesOf(other)).isEmpty();
    }

    // ------------------------------------------------------------------ API de administracion

    @Test
    void api_addListAndRemoveScopes_andTheAdminResponseShowsThem() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductEntity product = product(category, brand, true);
        String promotion = createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, end, null, null));

        String body = "{\"scopes\":[{\"type\":\"PRODUCT\",\"targetId\":\"" + product.getExternalId() + "\"},"
                + "{\"type\":\"CATEGORY\",\"targetId\":\"" + category.getExternalId() + "\"},"
                + "{\"type\":\"BRAND\",\"targetId\":\"" + brand.getExternalId() + "\"}]}";
        postJson(admin, "/api/promotions/" + promotion + "/scopes", body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scopes", hasSize(3)))
                .andExpect(jsonPath("$.scopes[?(@.type=='CATEGORY')].targetId").value(category.getExternalId().toString()))
                .andExpect(jsonPath("$.scopes[?(@.type=='BRAND')].targetName").value(brand.getName()));

        mockMvc.perform(get("/api/promotions/" + promotion + "/scopes").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));

        mockMvc.perform(delete("/api/promotions/{id}/scopes/CATEGORY/{t}", promotion, category.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scopes", hasSize(2)));
        mockMvc.perform(delete("/api/promotions/{id}/scopes/CATEGORY/{t}", promotion, category.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
    }

    @Test
    void api_createWithScopesInTheBody_andActivateWithScopesOnly() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        String body = promotionJson("Con alcance", "PERCENT_OFF", "10", null, null, start, end, null, null);
        body = body.substring(0, body.length() - 1) + ",\"scopes\":" + scopes("CATEGORY", category.getExternalId()) + "}";

        String id = idOf(postJson(admin, "/api/promotions", body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.scopes", hasSize(1))));

        postEmpty(admin, "/api/promotions/" + id + "/activate").andExpect(status().isOk());

        // El ultimo alcance de una promocion activa no se puede quitar
        mockMvc.perform(delete("/api/promotions/{id}/scopes/CATEGORY/{t}", id, category.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isConflict());
    }

    @Test
    void api_validatesTheSelectedEntities() throws Exception {
        String admin = adminToken();
        CategoryEntity inactiveCategory = transaction().execute(status -> categoryRepository.save(
                CategoryEntity.builder().name("Inactiva " + shortId()).active(false).build()));
        BrandEntity inactiveBrand = transaction().execute(status -> brandRepository.save(
                BrandEntity.builder().name("Inactiva " + shortId()).active(false).build()));
        ProductEntity inactiveProduct = product(category("C"), brand("B"), false);
        String promotion = createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, end, null, null));
        String url = "/api/promotions/" + promotion + "/scopes";

        postJson(admin, url, "{\"scopes\":" + scopes("CATEGORY", UUID.randomUUID()) + "}").andExpect(status().isNotFound());
        postJson(admin, url, "{\"scopes\":" + scopes("BRAND", UUID.randomUUID()) + "}").andExpect(status().isNotFound());
        postJson(admin, url, "{\"scopes\":" + scopes("PRODUCT", UUID.randomUUID()) + "}").andExpect(status().isNotFound());
        postJson(admin, url, "{\"scopes\":" + scopes("CATEGORY", inactiveCategory.getExternalId()) + "}").andExpect(status().isBadRequest());
        postJson(admin, url, "{\"scopes\":" + scopes("BRAND", inactiveBrand.getExternalId()) + "}").andExpect(status().isBadRequest());
        postJson(admin, url, "{\"scopes\":" + scopes("PRODUCT", inactiveProduct.getExternalId()) + "}").andExpect(status().isBadRequest());
        postJson(admin, url, "{\"scopes\":[{\"type\":\"VARIANT\",\"targetId\":\"" + UUID.randomUUID() + "\"}]}").andExpect(status().isBadRequest());
        postJson(admin, url, "{\"scopes\":[]}").andExpect(status().isBadRequest());
        postJson(admin, url, "{\"scopes\":[{\"type\":\"BRAND\"}]}").andExpect(status().isBadRequest());
    }

    @Test
    void api_fixedPriceOnlyAdmitsPointVariants() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        String fixed = createPromotion(admin, promotionJson("Fijo", "FIXED_PRICE", null, null, null, start, end, null, null));

        postJson(admin, "/api/promotions/" + fixed + "/scopes", "{\"scopes\":" + scopes("CATEGORY", category.getExternalId()) + "}")
                .andExpect(status().isBadRequest());

        // No se puede pasar a precio fijo una promocion con alcances dinamicos
        String percent = createPromotion(admin, promotionJson("Pct", "PERCENT_OFF", "10", null, null, start, end, null, null));
        postJson(admin, "/api/promotions/" + percent + "/scopes", "{\"scopes\":" + scopes("CATEGORY", category.getExternalId()) + "}")
                .andExpect(status().isOk());
        putJson(admin, "/api/promotions/" + percent, promotionJson("Pct", "FIXED_PRICE", null, null, null, start, end, null, null))
                .andExpect(status().isBadRequest());

        String body = promotionJson("Fijo con alcance", "FIXED_PRICE", null, null, null, start, end, null, null);
        body = body.substring(0, body.length() - 1) + ",\"scopes\":" + scopes("CATEGORY", category.getExternalId()) + "}";
        postJson(admin, "/api/promotions", body).andExpect(status().isBadRequest());
    }

    @Test
    void api_permissions_employeeManagesScopes_customerAndAnonymousCannot() throws Exception {
        CategoryEntity category = category("C");
        String admin = adminToken();
        String promotion = createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, end, null, null));
        String body = "{\"scopes\":" + scopes("CATEGORY", category.getExternalId()) + "}";

        postJson(registerCustomer(), "/api/promotions/" + promotion + "/scopes", body).andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/promotions/" + promotion + "/scopes").contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        postJson(employeeToken(), "/api/promotions/" + promotion + "/scopes", body).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ vistas publicas

    @Test
    void publicViews_expandTheScopesToTheCurrentVariants_includingTheOnesCreatedLater() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductVariantEntity first = wineIn(category, brand, "1000.00");
        live(admin, "Publica por categoria", "PERCENT_OFF", "20", null, null, scopes("CATEGORY", category.getExternalId()), null);
        ProductVariantEntity later = wineIn(category, brand, "500.00");

        mockMvc.perform(get("/api/catalog/promotions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name=='Publica por categoria')].variants[*].variantId")
                        .value(org.hamcrest.Matchers.hasItems(first.getExternalId().toString(), later.getExternalId().toString())));

        mockMvc.perform(get("/api/catalog/promotions/variants/" + later.getExternalId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].variants[0].previewFinalTotal").value(400.00));
    }

    // ------------------------------------------------------------------ concurrencia

    @Test
    void concurrently_newProductsAndPriceReads_alwaysSeeAConsistentPrice() throws Exception {
        String admin = adminToken();
        CategoryEntity category = category("C");
        BrandEntity brand = brand("B");
        ProductVariantEntity existing = wineIn(category, brand, "1000.00");
        String id = live(admin, "Concurrente", "PERCENT_OFF", "50", null, null, scopes("CATEGORY", category.getExternalId()), null);

        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Future<java.util.Set<String>>> readers = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                readers.add(pool.submit(() -> {
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (int n = 0; n < 40; n++) {
                        seen.add(quote(existing, 1).finalTotal().toPlainString());
                    }
                    return seen;
                }));
            }
            Future<List<ProductVariantEntity>> creator = pool.submit(() -> {
                List<ProductVariantEntity> created = new ArrayList<>();
                for (int n = 0; n < 5; n++) {
                    created.add(wineIn(category, brand, "200.00"));
                }
                return created;
            });
            Future<?> toggler = pool.submit(() -> {
                for (int n = 0; n < 8; n++) {
                    try {
                        postEmpty(admin, "/api/promotions/" + id + (n % 2 == 0 ? "/deactivate" : "/activate"));
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                }
            });

            toggler.get();
            for (Future<java.util.Set<String>> reader : readers) {
                // Solo existen dos precios posibles: con y sin promocion. Nunca un valor intermedio.
                assertThat(reader.get()).isSubsetOf("1000.00", "500.00");
            }

            // La promocion termino activa (8 cambios, el ultimo activa): todo lo creado durante el proceso la recibio
            postEmpty(admin, "/api/promotions/" + id + "/activate");
            for (ProductVariantEntity created : creator.get()) {
                assertThat(quote(created, 1).finalTotal()).isEqualByComparingTo("100.00");
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
