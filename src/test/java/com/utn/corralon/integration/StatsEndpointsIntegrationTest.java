package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Endpoints de estadisticas. Como la base es compartida entre suites, cada prueba mueve sus ventas a un periodo propio
 * del pasado (un anio distinto) y lo consulta con period=CUSTOM.
 */
class StatsEndpointsIntegrationTest extends AbstractPromotionIntegrationTest {

    private static final List<String> OPERATIONAL = List.of("summary", "sales-history", "top", "customers", "promotions", "low-stock",
            "idle-stock", "stock-history");
    private static final List<String> FINANCIAL = List.of("summary", "profitability", "promotions", "inventory-value",
            "inventory-history");
    private static final Pattern MONEY_KEY = Pattern.compile(
            "\"[^\"]*(price|cost|revenue|profit|margin|amount|discount|ticket|netsales|subtotal|value)[^\"]*\"\\s*:",
            Pattern.CASE_INSENSITIVE);

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void permissions_employeeSeesOperationsOnly_andOperationalResponsesCarryNoMoney() throws Exception {
        String admin = adminToken();
        String employee = employeeToken();
        String customer = registerCustomer();
        ProductVariantEntity variant = wine("1234.56");
        String order = sale(customer, variant, 1);
        moveSale(order, at(2000, 5, 10), "RECORDED");
        String range = "period=CUSTOM&from=2000-05-01&to=2000-05-31";

        for (String endpoint : OPERATIONAL) {
            String url = "/api/stats/operations/" + endpoint
                    + (endpoint.equals("low-stock") || endpoint.equals("idle-stock") ? "" : "?" + range);
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
            fetch(customer, url, 403);
            String body = fetch(employee, url, 200);
            fetch(admin, url, 200);
            assertThat(body).as(url).doesNotContain("1234.56", "@test.com");
            assertThat(MONEY_KEY.matcher(body).find()).as(url + " " + body).isFalse();
        }
        List<String> financial = new ArrayList<>(FINANCIAL.stream()
                .map(endpoint -> "/api/stats/finance/" + endpoint
                        + (endpoint.equals("inventory-value") ? "" : "?" + range)).toList());
        financial.add("/api/stats/finance/cost-evolution?variantId=" + variant.getExternalId());
        financial.add("/api/stats/finance/profitability?by=SUPPLIER&" + range);
        for (String url : financial) {
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
            fetch(customer, url, 403);
            assertThat(fetch(employee, url, 403)).doesNotContain("1234.56");
            fetch(admin, url, 200);
        }
        // Un parametro invalido no cambia la respuesta de permisos.
        fetch(employee, "/api/stats/finance/summary?period=CUSTOM", 403);
    }

    @Test
    void salesAreCountedByApprovalDate_onlyPaidAndApproved_andComparedWithThePreviousPeriod() throws Exception {
        String admin = adminToken();
        String customer = registerCustomer();
        ProductVariantEntity variant = wine("100");

        // Pedido de febrero aprobado en marzo: venta de marzo, pedido de febrero.
        String late = sale(customer, variant, 2);
        moveSale(late, at(2001, 3, 2), "RECOVERED_FROM_CREATED_AT");
        created(late, at(2001, 2, 27));
        String lastSecond = sale(customer, variant, 1);
        moveSale(lastSecond, LocalDateTime.of(2001, 3, 10, 23, 59, 59), "RECORDED");
        String nextDay = sale(customer, variant, 4);
        moveSale(nextDay, LocalDateTime.of(2001, 3, 11, 0, 0), "RECORDED");
        String previous = sale(customer, variant, 1);
        moveSale(previous, at(2001, 2, 20), "RECORDED");
        // No cuentan: sin pagar, pago rechazado y pedido cancelado.
        created(order(customer, variant, 7), at(2001, 3, 5));
        String rejected = sale(customer, variant, 8);
        moveSale(rejected, at(2001, 3, 5), "RECORDED");
        jdbc.update("UPDATE payments SET status = 'REJECTED' WHERE order_id = ?", orderId(rejected));
        String cancelled = sale(customer, variant, 9);
        moveSale(cancelled, at(2001, 3, 6), "RECORDED");
        jdbc.update("UPDATE orders SET status = 'CANCELLED' WHERE id = ?", orderId(cancelled));

        String range = "?period=CUSTOM&from=2001-03-01&to=2001-03-10";
        String body = fetch(admin, "/api/stats/operations/summary" + range, 200);
        assertThat(number(body, "$.current.sales")).isEqualTo(2);
        assertThat(number(body, "$.current.units")).isEqualTo(3);
        assertThat(number(body, "$.current.buyers")).isEqualTo(1);
        // Creados del 1 al 10 de marzo: el pendiente, el rechazado, el cancelado y los dos con aprobacion en marzo.
        assertThat(number(body, "$.current.orders.pendingPayment")).isEqualTo(1);
        assertThat(number(body, "$.current.orders.cancelled")).isEqualTo(1);
        assertThat(number(body, "$.previous.sales")).isEqualTo(1);
        assertThat(decimal(body, "$.changePercent.sales")).isEqualTo(100);
        assertThat(JsonPath.<String>read(body, "$.period.comparisonFrom")).isEqualTo("2001-02-19");
        assertThat(number(body, "$.dateQuality.approximateSales")).isEqualTo(1);
        assertThat(JsonPath.<Boolean>read(body, "$.dateQuality.containsApproximateDates")).isTrue();
        assertThat(JsonPath.<String>read(body, "$.dateQuality.note")).contains("APROXIMADA");
        assertThat(JsonPath.<Boolean>read(body, "$.comparisonDateQuality.containsApproximateDates")).isFalse();

        String money = fetch(admin, "/api/stats/finance/summary" + range, 200);
        assertThat(decimal(money, "$.current.revenue")).isEqualTo(300);
        assertThat(decimal(money, "$.previous.revenue")).isEqualTo(100);
        assertThat(decimal(money, "$.revenueChangePercent")).isEqualTo(200);
        assertThat(decimal(money, "$.current.averageTicket")).isEqualTo(150);
        assertThat(number(money, "$.dateQuality.approximateSales")).isEqualTo(1);

        String customers = fetch(admin, "/api/stats/operations/customers" + range, 200);
        assertThat(number(customers, "$.buyers")).isEqualTo(1);
        assertThat(number(customers, "$.repeatBuyers")).isEqualTo(1);
        assertThat(number(customers, "$.rows[0].purchases")).isEqualTo(2);
        assertThat(JsonPath.<String>read(customers, "$.rows[0].lastName")).isEqualTo("Lopez");
        assertThat(customers).doesNotContain("email", "@");

        // Una cuenta anonimizada sigue contando, sin nombre.
        Long buyer = jdbc.queryForObject("SELECT user_id FROM orders WHERE id = ?", Long.class, orderId(late));
        String email = jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, buyer);
        jdbc.update("UPDATE users SET email = ? WHERE id = ?", shortId() + "@deleted.invalid", buyer);
        String anonymized = fetch(admin, "/api/stats/operations/customers" + range, 200);
        // La base es compartida: se deja como estaba.
        jdbc.update("UPDATE users SET email = ? WHERE id = ?", email, buyer);
        assertThat(JsonPath.<String>read(anonymized, "$.rows[0].name")).isEqualTo("Cliente anonimizado");
        assertThat(JsonPath.<Object>read(anonymized, "$.rows[0].lastName")).isNull();

        // Periodo sin nada: ceros y sin porcentaje inventado.
        String empty = fetch(admin, "/api/stats/finance/summary?period=CUSTOM&from=1999-01-01&to=1999-01-31", 200);
        assertThat(decimal(empty, "$.current.revenue")).isZero();
        assertThat(JsonPath.<Object>read(empty, "$.revenueChangePercent")).isNull();
        assertThat(JsonPath.<Object>read(empty, "$.current.averageTicket")).isNull();
    }

    @Test
    void salesHistoryGroupsByDayWeekOrMonth_withRealZeros() throws Exception {
        String admin = adminToken();
        String customer = registerCustomer();
        ProductVariantEntity variant = wine("100");
        moveSale(sale(customer, variant, 2), at(2006, 3, 2), "RECOVERED_FROM_CREATED_AT");
        moveSale(sale(customer, variant, 3), at(2006, 3, 2), "RECORDED");
        moveSale(sale(customer, variant, 1), at(2006, 5, 31), "RECORDED");
        String url = "/api/stats/operations/sales-history?period=CUSTOM&";

        String days = fetch(admin, url + "from=2006-03-01&to=2006-03-31", 200);
        assertThat(JsonPath.<String>read(days, "$.granularity")).isEqualTo("DAY");
        assertThat(JsonPath.<List<Object>>read(days, "$.points")).hasSize(31);
        assertThat(number(days, "$.points[0].sales")).isZero();
        assertThat(number(days, "$.points[1].sales")).isEqualTo(2);
        assertThat(number(days, "$.points[1].units")).isEqualTo(5);
        assertThat(number(days, "$.points[1].approximateSales")).isEqualTo(1);
        assertThat(number(days, "$.dateQuality.approximateSales")).isEqualTo(1);

        // 1/3/2006 fue miercoles: la primera semana termina el domingo 5 y la ultima se recorta al periodo.
        String weeks = fetch(admin, url + "from=2006-03-01&to=2006-05-31", 200);
        assertThat(JsonPath.<String>read(weeks, "$.granularity")).isEqualTo("WEEK");
        assertThat(JsonPath.<String>read(weeks, "$.points[0].to")).isEqualTo("2006-03-05");
        assertThat(JsonPath.<String>read(weeks, "$.points[1].from")).isEqualTo("2006-03-06");
        assertThat(JsonPath.<List<String>>read(weeks, "$.points[-1:].to")).containsExactly("2006-05-31");

        String months = fetch(admin, url + "from=2006-01-15&to=2006-12-31", 200);
        assertThat(JsonPath.<String>read(months, "$.granularity")).isEqualTo("MONTH");
        assertThat(JsonPath.<List<Object>>read(months, "$.points")).hasSize(12);
        assertThat(JsonPath.<String>read(months, "$.points[0].from")).isEqualTo("2006-01-15");
        assertThat(number(months, "$.points[2].units")).isEqualTo(5);
        assertThat(number(months, "$.points[4].units")).isEqualTo(1);
    }

    @Test
    void costsAreSplitByOrigin_neverInvented_andNeverAddedTogether() throws Exception {
        String admin = adminToken();
        String customer = registerCustomer();
        // origen de la linea, origen inicial de la variante, costo
        String[][] cases = {
                {"DECLARED", "DECLARED", "60"},
                {"MIXED", "DECLARED", "60"},
                {"ESTIMATED_INITIAL_COST", "ESTIMATED_INITIAL_COST", "65"},
                {"MIXED", "ESTIMATED_INITIAL_COST", "65"},
                {"MIXED", null, "50"},
                {null, null, null},
        };
        for (String[] line : cases) {
            ProductVariantEntity variant = wine("100");
            String order = sale(customer, variant, 1);
            moveSale(order, at(2002, 4, 10), "RECORDED");
            jdbc.update("UPDATE order_items SET unit_cost = ?, unit_cost_source = ? WHERE order_id = ?",
                    line[2], line[0], orderId(order));
            jdbc.update("UPDATE product_variants SET initial_cost_source = ? WHERE id = ?", line[1], variant.getId());
        }

        String body = fetch(admin, "/api/stats/finance/summary?period=CUSTOM&from=2002-04-01&to=2002-04-30", 200);
        assertThat(JsonPath.<List<String>>read(body, "$.current.byCostBasis[*].basis"))
                .containsExactly("INFORMED", "ESTIMATED", "UNVERIFIABLE", "MISSING");
        group(body, 0, 2, 200, 120.0, 80.0, 40.0, 33.33);
        group(body, 1, 2, 200, 130.0, 70.0, 35.0, 33.33);
        group(body, 2, 1, 100, 50.0, 50.0, 50.0, 16.67);
        group(body, 3, 1, 100, null, null, null, 16.67);
        // No existe un total que mezcle los origenes.
        assertThat(body).doesNotContain("\"grossProfit\":200", "totalCost", "totalProfit");
    }

    @Test
    void rankingsAndProfitabilityUseWhatWasRecordedAtTheSale() throws Exception {
        String admin = adminToken();
        String customer = registerCustomer();
        ProductVariantEntity variant = wine("100");
        var product = productOf(variant);
        String recorded = sale(customer, variant, 3);
        moveSale(recorded, at(2003, 6, 10), "RECORDED");
        ProductVariantEntity legacy = wine("50");
        String old = sale(customer, legacy, 2);
        moveSale(old, at(2003, 6, 11), "RECOVERED_FROM_CREATED_AT");
        jdbc.update("""
                UPDATE order_items SET product_name_snapshot = NULL, product_id_snapshot = NULL,
                       category_id_snapshot = NULL, category_name_snapshot = NULL, brand_id_snapshot = NULL,
                       brand_name_snapshot = NULL, supplier_id_snapshot = NULL, supplier_name_snapshot = NULL,
                       price_source = NULL, discount_amount = NULL WHERE order_id = ?""", orderId(old));
        // Cambios posteriores a la venta: no deben verse.
        jdbc.update("UPDATE categories SET name = ? WHERE id = ?", "Despues " + shortId(), product.getCategory().getId());
        jdbc.update("UPDATE suppliers SET name = ? WHERE id = ?", "Despues " + shortId(), product.getSupplier().getId());
        jdbc.update("UPDATE products SET supplier_id = ? WHERE id = ?", productOf(legacy).getSupplier().getId(),
                product.getId());

        String range = "period=CUSTOM&from=2003-06-01&to=2003-06-30";
        for (String[] dimension : new String[][]{{"CATEGORY", product.getCategory().getName()},
                {"BRAND", product.getBrand().getName()}}) {
            String body = fetch(admin, "/api/stats/operations/top?by=" + dimension[0] + "&" + range, 200);
            assertThat(JsonPath.<List<String>>read(body, "$.rows[*].name")).containsExactly(dimension[1]);
            assertThat(number(body, "$.totalUnits")).isEqualTo(5);
            assertThat(number(body, "$.unclassifiedUnits")).isEqualTo(2);
        }
        // El producto se identifica por la variante vendida, incluso sin snapshot.
        String products = fetch(admin, "/api/stats/operations/top?by=PRODUCT&" + range, 200);
        assertThat(JsonPath.<List<String>>read(products, "$.rows[*].name"))
                .containsExactly(product.getName(), productOf(legacy).getName());
        assertThat(number(products, "$.unclassifiedUnits")).isZero();
        assertThat(JsonPath.<List<String>>read(
                fetch(admin, "/api/stats/operations/top?limit=1&" + range, 200), "$.rows[*].name")).hasSize(1);

        for (String by : List.of("CATEGORY", "SUPPLIER")) {
            String body = fetch(admin, "/api/stats/finance/profitability?by=" + by + "&" + range, 200);
            assertThat(JsonPath.<List<String>>read(body, "$.rows[*].name")).containsExactly(
                    by.equals("CATEGORY") ? product.getCategory().getName() : product.getSupplier().getName());
            assertThat(decimal(body, "$.rows[0].netSales")).isEqualTo(300);
            assertThat(JsonPath.<String>read(body, "$.unclassified.name")).isEqualTo("Sin datos históricos");
            assertThat(decimal(body, "$.unclassified.netSales")).isEqualTo(100);
            assertThat(decimal(body, "$.totalNetSales")).isEqualTo(400);
        }

        String promotions = fetch(admin, "/api/stats/operations/promotions?" + range, 200);
        assertThat(number(promotions, "$.unknownPromotionUnits")).isEqualTo(2);
        assertThat(number(promotions, "$.promotionUnits")).isZero();
    }

    @Test
    void promotions_reportUnitsToStaff_andResultsToAdministrators() throws Exception {
        String admin = adminToken();
        ProductVariantEntity promoted = wine("1000");
        String name = "Stats " + shortId();
        activatePromotion(admin, createPromotion(admin, promotionJson(name, "PERCENT_OFF", "10", null, null,
                now().minusHours(1), now().plusDays(1), null, variantsJson(promoted))));
        String order = sale(registerCustomer(), promoted, 2);
        moveSale(order, at(2004, 7, 10), "RECORDED");
        jdbc.update("UPDATE order_items SET unit_cost = 400, unit_cost_source = 'DECLARED' WHERE order_id = ?",
                orderId(order));
        String range = "?period=CUSTOM&from=2004-07-01&to=2004-07-31";

        String units = fetch(employeeToken(), "/api/stats/operations/promotions" + range, 200);
        assertThat(JsonPath.<String>read(units, "$.rows[0].name")).isEqualTo(name);
        assertThat(number(units, "$.rows[0].units")).isEqualTo(2);
        assertThat(number(units, "$.promotionUnits")).isEqualTo(2);

        String money = fetch(admin, "/api/stats/finance/promotions" + range, 200);
        assertThat(decimal(money, "$.rows[0].netSales")).isEqualTo(1800);
        assertThat(decimal(money, "$.rows[0].discount")).isEqualTo(200);
        assertThat(decimal(money, "$.rows[0].byCostBasis[0].grossProfit")).isEqualTo(1000);
    }

    @Test
    void lowStockMatchesTheStockScreen_includingTheLimit() throws Exception {
        String employee = employeeToken();
        ProductVariantEntity atLimit = createVariant(10);
        ProductVariantEntity above = createVariant(11);
        ProductVariantEntity inactive = addVariant(atLimit, "Inactiva", "100", 0, false);

        List<String> ids = allIds(employee, "/api/stats/operations/low-stock");
        assertThat(ids).contains(atLimit.getExternalId().toString())
                .doesNotContain(above.getExternalId().toString(), inactive.getExternalId().toString());
        int screen = JsonPath.read(fetch(employee, "/api/product-variants/stock", 200), "$.lowStockCount");
        String body = fetch(employee, "/api/stats/operations/low-stock", 200);
        assertThat(number(body, "$.count")).isEqualTo(screen).isEqualTo(ids.size());
        assertThat(number(body, "$.lowStockThreshold")).isEqualTo(10);
    }

    @Test
    void idleStockIsStockWithoutSalesInNinetyDays() throws Exception {
        String employee = employeeToken();
        String customer = registerCustomer();
        LocalDateTime longAgo = AppTime.now().minusDays(200);
        ProductVariantEntity neverSold = wine("100");
        ProductVariantEntity unknownAge = wine("100");
        ProductVariantEntity brandNew = wine("100");
        ProductVariantEntity empty = createVariant(0);
        ProductVariantEntity soldNow = wine("100");
        ProductVariantEntity soldLongAgo = wine("100");
        sale(customer, soldNow, 1);
        moveSale(sale(customer, soldLongAgo, 1), longAgo, "RECOVERED_FROM_CREATED_AT");
        for (ProductVariantEntity variant : List.of(neverSold, empty, soldNow, soldLongAgo)) {
            jdbc.update("UPDATE product_variants SET created_at = ? WHERE id = ?", longAgo.minusDays(1), variant.getId());
        }
        jdbc.update("UPDATE product_variants SET created_at = NULL WHERE id = ?", unknownAge.getId());

        List<String> ids = allIds(employee, "/api/stats/operations/idle-stock");
        assertThat(ids).contains(neverSold.getExternalId().toString(), unknownAge.getExternalId().toString(),
                        soldLongAgo.getExternalId().toString())
                .doesNotContain(brandNew.getExternalId().toString(), empty.getExternalId().toString(),
                        soldNow.getExternalId().toString());

        Map<String, Object> old = row(employee, soldLongAgo);
        assertThat(old.get("lastSaleDate")).isEqualTo(longAgo.toLocalDate().toString());
        assertThat(old.get("lastSaleDateApproximate")).isEqualTo(true);
        assertThat(row(employee, unknownAge).get("ageKnown")).isEqualTo(false);
        assertThat(row(employee, neverSold).get("lastSaleDate")).isNull();
    }

    @Test
    void inventoryHistoryShowsOnlyTheCapturedDays() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(5);
        jdbc.update("UPDATE product_variants SET initial_cost_source = 'DECLARED' WHERE id = ?", variant.getId());
        String range = "period=CUSTOM&from=2005-01-01&to=2005-01-03";

        String none = fetch(admin, "/api/stats/operations/stock-history?" + range, 200);
        assertThat(JsonPath.<List<Object>>read(none, "$.points")).isEmpty();
        assertThat(number(none, "$.coverage.capturedDays")).isZero();
        assertThat(JsonPath.<String>read(none, "$.coverage.message")).isNotBlank();

        try {
            for (LocalDate day : List.of(LocalDate.of(2005, 1, 1), LocalDate.of(2005, 1, 3))) {
                jdbc.update("INSERT INTO inventory_snapshot_runs (snapshot_date, status, timing, started_at, finished_at, "
                        + "variants_captured) VALUES (?, 'SUCCESS', 'ON_TIME', ?, ?, 1)", day, day.atStartOfDay(),
                        day.atStartOfDay());
                jdbc.update("INSERT INTO inventory_snapshots (snapshot_date, variant_id, captured_at, stock, average_cost, "
                        + "cost_source, sale_price, cost_value, sale_value, variant_active) "
                        + "VALUES (?, ?, ?, 5, 60, 'MIXED', 100, 300, 500, 1)", day, variant.getId(), day.atStartOfDay());
            }
            String units = fetch(admin, "/api/stats/operations/stock-history?" + range, 200);
            assertThat(JsonPath.<List<String>>read(units, "$.points[*].date"))
                    .containsExactly("2005-01-01", "2005-01-03");
            assertThat(number(units, "$.points[0].activeUnits")).isEqualTo(5);
            assertThat(number(units, "$.coverage.missingDays")).isEqualTo(1);
            assertThat(JsonPath.<String>read(units, "$.coverage.message")).contains("no se reconstruyen");

            String money = fetch(admin, "/api/stats/finance/inventory-history?" + range, 200);
            assertThat(decimal(money, "$.points[0].byCostBasis[0].costValue")).isEqualTo(300);
            assertThat(decimal(money, "$.points[0].byCostBasis[0].saleValue")).isEqualTo(500);
            assertThat(JsonPath.<Object>read(money, "$.points[0].byCostBasis[3].costValue")).isNull();

            assertThat(JsonPath.<List<Object>>read(fetch(admin, "/api/stats/operations/stock-history?variantId="
                    + UUID.randomUUID() + "&" + range, 200), "$.points")).isEmpty();
        } finally {
            jdbc.update("DELETE FROM inventory_snapshots WHERE snapshot_date < '2006-01-01'");
            jdbc.update("DELETE FROM inventory_snapshot_runs WHERE snapshot_date < '2006-01-01'");
        }
    }

    @Test
    void inventoryValueAndCostEvolutionComeFromRecordedCosts() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(0);
        String url = "/api/stats/finance/inventory-value";
        String before = fetch(admin, url, 200);
        postJson(admin, "/api/product-variants/stock/entry", "{\"variantId\":\"" + variant.getExternalId()
                + "\",\"quantity\":4,\"unitCost\":25,\"receivedOn\":\"" + LocalDate.now(AppTime.ARGENTINA) + "\"}")
                .andExpect(status().is2xxSuccessful());
        String after = fetch(admin, url, 200);
        assertThat(decimal(after, "$.activeVariants[0].costValue") - decimal(before, "$.activeVariants[0].costValue"))
                .isEqualTo(100);

        String body = fetch(admin, "/api/stats/finance/cost-evolution?variantId=" + variant.getExternalId(), 200);
        assertThat(decimal(body, "$.currentAverageCost")).isEqualTo(25);
        assertThat(JsonPath.<String>read(body, "$.currentCostBasis")).isEqualTo("INFORMED");
        assertThat(number(body, "$.periodPurchases.units")).isEqualTo(4);
        assertThat(decimal(body, "$.periodPurchases.amount")).isEqualTo(100);
        assertThat(JsonPath.<Boolean>read(body, "$.points[0].purchase")).isTrue();

        fetch(admin, "/api/stats/finance/cost-evolution", 400);
        fetch(admin, "/api/stats/finance/cost-evolution?variantId=" + UUID.randomUUID(), 404);
    }

    @Test
    void invalidParametersAreRejected() throws Exception {
        String admin = adminToken();
        LocalDate today = LocalDate.now(AppTime.ARGENTINA);

        for (String query : List.of("period=CUSTOM", "period=CUSTOM&from=2020-01-02&to=2020-01-01",
                "period=CUSTOM&from=2020-01-01&to=2022-01-01", "period=CUSTOM&from=" + today + "&to=" + today.plusDays(1),
                "period=LAST_7_DAYS&from=2020-01-01", "period=NADA", "period=CUSTOM&from=ayer&to=hoy")) {
            fetch(admin, "/api/stats/operations/summary?" + query, 400);
            fetch(admin, "/api/stats/finance/summary?" + query, 400);
        }
        fetch(admin, "/api/stats/operations/top?by=SUPPLIER", 400);
        for (String period : List.of("LAST_7_DAYS", "LAST_30_DAYS", "LAST_90_DAYS", "CURRENT_MONTH", "CURRENT_YEAR",
                "PREVIOUS_YEAR")) {
            fetch(admin, "/api/stats/operations/summary?period=" + period, 200);
        }
    }

    // ------------------------------------------------------------- ayudas

    private static LocalDateTime at(int year, int month, int day) {
        return LocalDateTime.of(year, month, day, 12, 0);
    }

    private String fetch(String token, String url, int expected) throws Exception {
        return mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().is(expected))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static long number(String body, String path) {
        return JsonPath.<Number>read(body, path).longValue();
    }

    private static double decimal(String body, String path) {
        return JsonPath.<Number>read(body, path).doubleValue();
    }

    private static void group(String body, int index, long lines, double netSales, Double cost, Double profit,
                              Double margin, double share) {
        String path = "$.current.byCostBasis[" + index + "].";
        assertThat(number(body, path + "lines")).isEqualTo(lines);
        assertThat(decimal(body, path + "netSales")).isEqualTo(netSales);
        assertThat(decimal(body, path + "salesSharePercent")).isEqualTo(share);
        for (Object[] field : new Object[][]{{"cost", cost}, {"grossProfit", profit}, {"marginPercent", margin}}) {
            Number value = JsonPath.read(body, path + field[0]);
            assertThat(value == null ? null : value.doubleValue()).as((String) field[0]).isEqualTo(field[1]);
        }
    }

    private List<String> allIds(String token, String url) throws Exception {
        return allRows(token, url).stream().map(row -> (String) row.get("variantId")).toList();
    }

    private Map<String, Object> row(String token, ProductVariantEntity variant) throws Exception {
        return allRows(token, "/api/stats/operations/idle-stock").stream()
                .filter(row -> variant.getExternalId().toString().equals(row.get("variantId")))
                .findFirst().orElseThrow();
    }

    private List<Map<String, Object>> allRows(String token, String url) throws Exception {
        List<Map<String, Object>> rows = new ArrayList<>();
        int page = 0;
        int totalPages;
        do {
            String body = fetch(token, url + "?size=100&page=" + page, 200);
            rows.addAll(JsonPath.<List<Map<String, Object>>>read(body, "$.content"));
            totalPages = JsonPath.read(body, "$.page.totalPages");
        } while (++page < totalPages);
        return rows;
    }

    private String order(String customer, ProductVariantEntity variant, int quantity) throws Exception {
        postJson(customer, "/api/carts/items",
                "{\"productVariantId\":\"" + variant.getExternalId() + "\",\"quantity\":" + quantity + "}")
                .andExpect(status().isOk());
        return JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.externalId");
    }

    private String sale(String customer, ProductVariantEntity variant, int quantity) throws Exception {
        String order = order(customer, variant, quantity);
        postJson(customer, "/api/payments/pay", "{\"orderId\":\"" + order + "\",\"paymentMethod\":\"TRANSFER\"}")
                .andExpect(status().is2xxSuccessful());
        confirmPayment(order);
        return order;
    }

    private long orderId(String order) {
        return jdbc.queryForObject("SELECT id FROM orders WHERE external_id = UUID_TO_BIN(?)", Long.class, order);
    }

    private void created(String order, LocalDateTime when) {
        jdbc.update("UPDATE orders SET created_at = ? WHERE id = ?", when, orderId(order));
    }

    /** Ubica el pedido y su aprobacion en otra fecha (solo en la base de pruebas). */
    private void moveSale(String order, LocalDateTime when, String source) {
        created(order, when);
        jdbc.update("UPDATE payments SET approved_at = ?, approved_at_source = ?, created_at = ? WHERE order_id = ?",
                when, source, when, orderId(order));
    }
}
