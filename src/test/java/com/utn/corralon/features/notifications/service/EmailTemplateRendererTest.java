package com.utn.corralon.features.notifications.service;

import com.utn.corralon.features.notifications.service.EmailTemplateRenderer.RenderedEmail;
import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.offer_product.dto.OfferProductResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.orderItem.dto.OrderItemResponseDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Los correos: contenido en espanol, escape de datos del usuario, enlaces al frontend y aspecto de la web. */
class EmailTemplateRendererTest {

    private static final String FRONTEND = "http://localhost:4200";
    private static final UUID ORDER_ID = UUID.fromString("abcdef12-3456-7890-abcd-ef1234567890");

    private final EmailTemplateRenderer renderer = new EmailTemplateRenderer(FRONTEND + "/");

    private static OrderResponseDTO order(DeliveryType delivery, OrderStatus status) {
        OrderResponseDTO order = new OrderResponseDTO();
        order.setExternalId(ORDER_ID);
        order.setStatus(status);
        order.setDeliveryType(delivery);
        order.setTotal(new BigDecimal("4350.50"));
        order.setCreatedAt(LocalDateTime.of(2026, 11, 20, 18, 30));
        order.setExpiresAt(LocalDateTime.of(2026, 11, 20, 19, 30));
        if (delivery == DeliveryType.DELIVERY) {
            order.setDeliveryStreet("Av. San Martín");
            order.setDeliveryStreetNumber("1234");
            order.setDeliveryFloor("3");
            order.setDeliveryApartmentNumber("B");
            order.setDeliveryCity("Rosario");
            order.setDeliveryZipCode("2000");
        }

        OrderItemResponseDTO item = new OrderItemResponseDTO();
        item.setProductName("Malbec Reserva");
        item.setVariantAttribute("750 ml");
        item.setQuantity(2);
        item.setUnitPrice(new BigDecimal("1450.25"));
        item.setSubtotal(new BigDecimal("2900.50"));
        order.setItems(List.of(item));
        return order;
    }

    private static void assertCleanRender(RenderedEmail email) {
        assertThat(email.html()).startsWith("<!DOCTYPE html>").contains("lang=\"es\"");
        // Sin restos de Thymeleaf (ojo: "width:" contiene "th:", por eso se busca el atributo completo).
        assertThat(email.html()).doesNotContain("${").doesNotContain("[[").doesNotContainPattern("\sth:[a-z]+=");
        assertThat(email.text()).doesNotContain("${").doesNotContain("[(").doesNotContain("[#");
        assertThat(email.subject()).isNotBlank();
        // Nada del texto en ingles ni de la marca anterior.
        assertThat(email.html() + email.text() + email.subject())
                .doesNotContain("Hi ").doesNotContain("Corralon").doesNotContain("Thanks");
    }

    // ------------------------------------------------------------- aspecto

    @Test
    void everyEmailShowsTheWebsiteBrand_footerAndColors() {
        RenderedEmail email = renderer.welcome("Ana");

        assertThat(email.html())
                .contains("Vinoteca")
                .contains(">HTTP<")
                .contains("Los mejores vinos de LATAM.")
                // Colores y tipografia tomados de styles.css y del frontend.
                .contains("#f6f1e9", "#fffdf9", "#e4d9cf", "#282127", "#673451", "#c5a77b")
                .contains("Georgia")
                .contains("border-radius:18px")
                .contains("border-radius:9px")
                // Version movil y modo oscuro.
                .contains("max-width: 620px")
                .contains("prefers-color-scheme: dark")
                .contains("#1c171c", "#292229", "#a36e91")
                // Compatibilidad: maquetado con tablas y sin CSS moderno.
                .contains("role=\"presentation\"")
                .doesNotContain("display:flex").doesNotContain("display: flex").doesNotContain("display:grid");
    }

    @Test
    void theHtmlHasAPlainTextAlternative() {
        RenderedEmail email = renderer.welcome("Ana");

        assertThat(email.text()).contains("Ana").contains("Explorar vinos").contains(FRONTEND + "/products");
        assertThat(email.text()).doesNotContain("<");
    }

    // ------------------------------------------------------------- contenido

    @Test
    void welcome_isInSpanishAndLinksToTheFrontendCatalog() {
        RenderedEmail email = renderer.welcome("Ana");

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Te damos la bienvenida a Vinoteca HTTP");
        assertThat(email.html()).contains("¡Te damos la bienvenida, <span>Ana</span>!")
                .contains("href=\"" + FRONTEND + "/products\"");
        // El enlace ya no apunta a una ruta de la API ni al puerto de la API.
        assertThat(email.html()).doesNotContain("/products/search").doesNotContain("8080").doesNotContain("8081");
    }

    @Test
    void passwordChanged_showsWhenItHappened() {
        RenderedEmail email = renderer.passwordChanged("Ana", LocalDateTime.of(2026, 11, 20, 9, 5));

        assertCleanRender(email);
        assertThat(email.html()).contains("20/11/2026 09:05").contains("Si no fuiste vos");
        assertThat(email.text()).contains("20/11/2026 09:05");
    }

    @Test
    void orderReceived_asksToPayBeforeTheDeadline() {
        RenderedEmail email = renderer.orderReceived("Ana", order(DeliveryType.PICKUP, OrderStatus.PENDING_PAYMENT));

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Recibimos tu pedido #ABCDEF12");
        assertThat(email.html())
                .contains("Recibimos tu pedido")
                .contains("#ABCDEF12")
                .contains("Malbec Reserva").contains("750 ml").contains("× 2")
                .contains("$ 4.350,50")
                .contains("Pagalo antes del").contains("20/11/2026 19:30")
                .contains("Retiro en el local")
                .contains("href=\"" + FRONTEND + "/orders/" + ORDER_ID + "\"")
                .contains("Pagar mi pedido");
        assertThat(email.text()).contains("Pagalo antes del 20/11/2026 19:30").contains("Total: $ 4.350,50");
        // Un pedido recibido NO es una compra confirmada.
        assertThat(email.html() + email.text()).doesNotContain("Compra confirmada");
    }

    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 11, 20, 18, 31);

    @Test
    void purchaseConfirmed_confirmsThePaymentAndShowsTheDeliveryAddress() {
        RenderedEmail email = renderer.purchaseConfirmed("Ana", order(DeliveryType.DELIVERY, OrderStatus.PAID), PAID_AT);

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Compra confirmada: pedido #ABCDEF12");
        assertThat(email.html())
                .contains("¡Compra confirmada!")
                .contains("acreditamos el pago")
                .contains("Envío a domicilio")
                .contains("Av. San Martín 1234, piso 3, depto. B, Rosario (CP 2000)")
                .doesNotContain("Pagalo antes");
    }

    @Test
    void purchaseConfirmed_showsQuantityUnitPriceSubtotalAndTotal_inHtmlAndPlainText() {
        RenderedEmail email = renderer.purchaseConfirmed("Ana", order(DeliveryType.PICKUP, OrderStatus.PAID), PAID_AT);

        assertCleanRender(email);
        assertThat(email.html())
                .contains("Producto").contains("Cant.").contains("Precio unit.")
                .contains("Malbec Reserva").contains("750 ml")
                .contains("$ 1.450,25").contains("$ 2.900,50")
                .contains("Subtotal").contains("$ 4.350,50")
                .contains("Gracias por elegir");
        // Mismo contenido en el texto plano.
        assertThat(email.text())
                .contains("Cantidad: 2").contains("Precio unitario: $ 1.450,25")
                .contains("Subtotal: $ 2.900,50").contains("Total: $ 4.350,50")
                .contains("Gracias por elegir");
    }

    @Test
    void purchaseConfirmed_usesThePaymentDateAsPurchaseDate() {
        RenderedEmail email = renderer.purchaseConfirmed("Ana", order(DeliveryType.PICKUP, OrderStatus.PAID), PAID_AT);

        // El pedido se creo a las 18:30; el pago se aprobo a las 18:31.
        assertThat(email.html()).contains("Fecha de compra").contains("20/11/2026 18:31");
        assertThat(email.text()).contains("Fecha de compra: 20/11/2026 18:31");
        assertThat(email.html() + email.text()).doesNotContain("18:30");
    }

    @Test
    void purchaseConfirmed_withoutPaymentDate_fallsBackToTheOrderDate() {
        RenderedEmail email = renderer.purchaseConfirmed("Ana", order(DeliveryType.PICKUP, OrderStatus.PAID), null);

        assertCleanRender(email);
        assertThat(email.text()).contains("Fecha de compra: 20/11/2026 18:30");
    }

    @Test
    void purchaseConfirmed_forAPickup_hasNoAddress_andForADelivery_hasIt() {
        RenderedEmail pickup = renderer.purchaseConfirmed("Ana", order(DeliveryType.PICKUP, OrderStatus.PAID), PAID_AT);
        RenderedEmail delivery = renderer.purchaseConfirmed("Ana", order(DeliveryType.DELIVERY, OrderStatus.PAID), PAID_AT);

        assertThat(pickup.html() + pickup.text()).contains("Retiro en el local").doesNotContain("Av. San Martín");
        assertThat(delivery.html() + delivery.text()).contains("Envío a domicilio")
                .contains("Av. San Martín 1234, piso 3, depto. B, Rosario (CP 2000)");
    }

    @Test
    void purchaseConfirmed_sumsTheStoredItemSubtotals_forSeveralItems() {
        OrderResponseDTO order = order(DeliveryType.PICKUP, OrderStatus.PAID);
        OrderItemResponseDTO second = new OrderItemResponseDTO();
        second.setProductName("Torrontés");
        second.setQuantity(1);
        second.setUnitPrice(new BigDecimal("1450.00"));
        second.setSubtotal(new BigDecimal("1450.00"));
        order.setItems(List.of(order.getItems().get(0), second));
        order.setTotal(new BigDecimal("4350.50"));

        RenderedEmail email = renderer.purchaseConfirmed("Ana", order, PAID_AT);

        assertThat(email.text()).contains("Subtotal: $ 4.350,50").contains("Total: $ 4.350,50")
                .contains("Torrontés").contains("Precio unitario: $ 1.450,00");
    }

    @Test
    void purchaseConfirmed_escapesUserDataInTheHtml() {
        OrderResponseDTO order = order(DeliveryType.DELIVERY, OrderStatus.PAID);
        order.getItems().get(0).setProductName("<script>alert(1)</script>");
        order.setDeliveryStreet("<b>Calle</b>");

        RenderedEmail email = renderer.purchaseConfirmed("<i>Ana</i>", order, PAID_AT);

        assertThat(email.html()).doesNotContain("<script>").doesNotContain("<b>Calle").doesNotContain("<i>Ana");
        assertThat(email.text()).contains("<script>alert(1)</script>");
    }

    @Test
    void purchaseConfirmed_isResponsive_andKeepsTheBrandStyle() {
        RenderedEmail email = renderer.purchaseConfirmed("Ana", order(DeliveryType.PICKUP, OrderStatus.PAID), PAID_AT);

        assertThat(email.html())
                .contains("name=\"viewport\"").contains("max-width: 620px").contains("prefers-color-scheme: dark")
                .contains("#673451").contains("#c5a77b").contains("Georgia");
    }

    @Test
    void orderCancelled_explainsTheReasonInSpanish() {
        RenderedEmail email = renderer.orderCancelled("Ana", order(DeliveryType.PICKUP, OrderStatus.CANCELLED),
                "Venció el plazo para pagar el pedido.");

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Tu pedido #ABCDEF12 fue cancelado");
        assertThat(email.html()).contains("Motivo:").contains("Venció el plazo para pagar el pedido.")
                .contains("El stock reservado se liberó").contains("Seguir comprando");
    }

    @Test
    void orderCancelled_withoutReason_usesAGenericOne() {
        RenderedEmail email = renderer.orderCancelled("Ana", order(DeliveryType.PICKUP, OrderStatus.CANCELLED), null);

        assertThat(email.html()).contains("El pedido fue cancelado.");
    }

    @Test
    void orderStatusChanged_translatesTheStatus() {
        RenderedEmail email = renderer.orderStatusChanged("Ana", order(DeliveryType.PICKUP, OrderStatus.PAID), "CANCELLED");

        assertCleanRender(email);
        assertThat(email.html()).contains("Cancelado").doesNotContain("CANCELLED");
    }

    @Test
    void promotion_isAvailableForALaterTask() {
        OfferResponseDTO offer = new OfferResponseDTO(UUID.randomUUID(), "Vendimia", new BigDecimal("15.00"),
                LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 15, 0, 0), true,
                List.of(new OfferProductResponseDTO(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("900"))));

        RenderedEmail email = renderer.promotion("Ana", offer);

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Nueva promoción: Vendimia");
        assertThat(email.html()).contains("15</span>% de descuento").contains("01/12/2026 00:00");
    }

    // ------------------------------------------------------------- seguridad

    @Test
    void userData_isEscapedInTheHtml_butReadableInThePlainText() {
        String hostile = "<script>alert('x')</script>";

        OrderResponseDTO order = order(DeliveryType.PICKUP, OrderStatus.PENDING_PAYMENT);
        order.getItems().get(0).setProductName(hostile);

        RenderedEmail email = renderer.orderReceived(hostile, order);

        assertThat(email.html()).doesNotContain("<script>").contains("&lt;script&gt;");
        assertThat(email.subject()).doesNotContain("<script>");
    }

    @Test
    void anOrderWithoutProductNamesOrDeliveryData_stillRenders() {
        OrderResponseDTO order = order(DeliveryType.DELIVERY, OrderStatus.PENDING_PAYMENT);
        order.setExpiresAt(null);
        order.setDeliveryStreet(null);
        order.setDeliveryStreetNumber(null);
        order.setDeliveryFloor(null);
        order.setDeliveryApartmentNumber(null);
        order.setDeliveryCity(null);
        order.setDeliveryZipCode(null);
        order.getItems().get(0).setProductName(null);
        order.getItems().get(0).setVariantAttribute(null);

        RenderedEmail email = renderer.orderReceived(null, order);

        assertCleanRender(email);
        assertThat(email.html()).contains("Producto").doesNotContain("Pagalo antes");
    }

    // ------------------------------------------------------------- verificacion de correo

    @Test
    void emailVerification_hasTheConfirmButton_theLinkAndTheValidity() {
        String link = "http://localhost:4200/verify-email?token=abc123_-XYZ";

        RenderedEmail email = renderer.emailVerification("Ana", link);

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Confirmá tu dirección de correo en Vinoteca HTTP");
        assertThat(email.html())
                .contains("Confirmá tu dirección de correo")
                .contains("Confirmar mi dirección de correo")
                .contains("href=\"" + link + "\"")
                .contains("24</span> horas")
                .contains("solo se puede usar una vez")
                .contains("Si no creaste esta cuenta")
                .doesNotContain("copiá y pegá");
        // El enlace vive solo en el boton: la URL con el token no se muestra como texto.
        assertThat(visibleText(email.html())).doesNotContain("verify-email").doesNotContain("token=").doesNotContain("http");
        // La version de texto plano solo la ven los clientes sin HTML: sin boton, ahi va el enlace.
        assertThat(email.text())
                .contains("Confirmar mi dirección de correo:")
                .contains(link)
                .contains("vence en 24 horas");
    }

    @Test
    void passwordReset_hasTheButton_theValidityInMinutes_andNoVisibleUrl() {
        String link = "http://localhost:4200/reset-password?token=eyJhbGciOi.PAYLOAD.FIRMA";

        RenderedEmail email = renderer.passwordReset("Ana", link);

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Restablecé tu contraseña en Vinoteca HTTP");
        assertThat(email.html())
                .contains("Restablecé tu contraseña")
                .contains("Restablecer mi contraseña")
                .contains("href=\"" + link + "\"")
                .contains("30</span> minutos")
                .contains("solo se puede usar una vez")
                .contains("Si no lo pediste vos")
                .doesNotContain("copiá y pegá");
        // El enlace vive solo en el boton: la URL con el token no se muestra como texto.
        assertThat(visibleText(email.html())).doesNotContain("reset-password").doesNotContain("token=");
        // La version de texto plano (clientes sin HTML) si lo lleva, porque no tiene boton.
        assertThat(email.text()).contains("Restablecer mi contraseña:").contains(link).contains("vence en 30 minutos");
    }

    @Test
    void passwordReset_escapesTheUsersName() {
        RenderedEmail email = renderer.passwordReset("<script>alert(1)</script>", "http://localhost:4200/reset-password?token=x");

        assertThat(email.html()).doesNotContain("<script>alert(1)</script>").contains("&lt;script&gt;");
    }

    /** Lo que ve una persona en un cliente con HTML: el contenido sin etiquetas ni atributos (el href no cuenta). */
    private static String visibleText(String html) {
        return html.replaceAll("(?s)<style.*?</style>", "").replaceAll("(?s)<[^>]+>", " ");
    }

    @Test
    void emailChangeConfirmation_namesTheNewAddress_andExplainsTheCurrentOneKeepsWorking() {
        String link = "http://localhost:4200/verify-email?token=xyz";

        RenderedEmail email = renderer.emailChangeConfirmation("Ana", "nuevo@correo.com", link);

        assertCleanRender(email);
        assertThat(email.subject()).isEqualTo("Confirmá tu nuevo correo en Vinoteca HTTP");
        assertThat(email.html())
                .contains("nuevo@correo.com")
                .contains("sigue funcionando con tu correo actual")
                .contains("Confirmar mi nueva dirección de correo")
                .contains("href=\"" + link + "\"")
                .contains("Si no fuiste vos")
                .doesNotContain("copiá y pegá");
        assertThat(visibleText(email.html())).doesNotContain("verify-email").doesNotContain("token=");
        assertThat(email.text()).contains("nuevo@correo.com").contains(link);
    }

    @Test
    void verificationEmails_escapeTheUsersName() {
        RenderedEmail email = renderer.emailVerification("<img src=x onerror=alert(1)>", "http://localhost:4200/verify-email?token=t");

        assertThat(email.html()).doesNotContain("<img src=x").contains("&lt;img");
    }

    // ------------------------------------------------------------- desglose de precios (V6 / etapa 2)

    /** 3 unidades de $10.000 con 2x1: paga $20.000. unit_price es el efectivo (6.666,67) y NO debe mostrarse. */
    private static OrderResponseDTO orderWithTwoForOne() {
        OrderResponseDTO order = order(DeliveryType.PICKUP, OrderStatus.PAID);
        OrderItemResponseDTO item = order.getItems().get(0);
        item.setProductName("Malbec Reserva");
        item.setQuantity(3);
        item.setUnitPrice(new BigDecimal("6666.67"));
        item.setSubtotal(new BigDecimal("20000.00"));
        item.setOriginalUnitPrice(new BigDecimal("10000.00"));
        item.setOriginalTotal(new BigDecimal("30000.00"));
        item.setDiscountAmount(new BigDecimal("10000.00"));
        item.setPriceSource(com.utn.corralon.features.pricing.engine.PriceSource.PROMOTION);
        item.setPromotionName("Fin de semana");
        item.setPromotionDetail("2x1");
        order.setItemsOriginalTotal(new BigDecimal("30000.00"));
        order.setPromotionsDiscountTotal(new BigDecimal("10000.00"));
        order.setTotal(new BigDecimal("20000.00"));
        return order;
    }

    @Test
    void purchaseConfirmed_showsListPriceDiscountWithItsPromotionAndTheFinalSubtotal() {
        RenderedEmail email = renderer.purchaseConfirmed("Ana", orderWithTwoForOne(), PAID_AT);

        assertCleanRender(email);

        for (String body : new String[] {email.text(), email.html()}) {
            assertThat(body)
                    .contains("Precio de lista")
                    .contains("$ 10.000,00")
                    .contains("Promo «Fin de semana» (2x1)")
                    .contains("−$ 10.000,00")
                    .contains("Subtotal sin descuentos")
                    .contains("$ 30.000,00")
                    .contains("Descuentos")
                    .contains("$ 20.000,00");
            // El unitario efectivo es referencial: nunca se muestra ni se usa para armar importes.
            assertThat(body).doesNotContain("6.666,67").doesNotContain("Precio unitario");
        }

        assertThat(email.text())
                .contains("Cantidad: 3 - Precio de lista: $ 10.000,00 - Subtotal: $ 20.000,00")
                .contains("Promo «Fin de semana» (2x1): −$ 10.000,00")
                .contains("Subtotal sin descuentos: $ 30.000,00")
                .contains("Descuentos: −$ 10.000,00")
                .contains("Total: $ 20.000,00");
    }

    @Test
    void purchaseConfirmed_wholesaleDiscountIsLabelledAsWholesalePrice() {
        OrderResponseDTO order = orderWithTwoForOne();
        OrderItemResponseDTO item = order.getItems().get(0);
        item.setQuantity(5);
        item.setUnitPrice(new BigDecimal("8500.00"));
        item.setSubtotal(new BigDecimal("42500.00"));
        item.setOriginalTotal(new BigDecimal("50000.00"));
        item.setDiscountAmount(new BigDecimal("7500.00"));
        item.setPriceSource(com.utn.corralon.features.pricing.engine.PriceSource.WHOLESALE);
        item.setPromotionName(null);
        item.setPromotionDetail(null);
        order.setItemsOriginalTotal(new BigDecimal("50000.00"));
        order.setPromotionsDiscountTotal(new BigDecimal("7500.00"));
        order.setTotal(new BigDecimal("42500.00"));

        RenderedEmail email = renderer.purchaseConfirmed("Ana", order, PAID_AT);

        assertThat(email.text()).contains("Precio mayorista: −$ 7.500,00").contains("Total: $ 42.500,00");
        assertThat(email.html()).contains("Precio mayorista").contains("−$ 7.500,00");
    }

    @Test
    void purchaseConfirmed_withBreakdownButNoDiscount_hasNoDiscountLines() {
        OrderResponseDTO order = order(DeliveryType.PICKUP, OrderStatus.PAID);
        OrderItemResponseDTO item = order.getItems().get(0);
        item.setOriginalUnitPrice(new BigDecimal("1450.25"));
        item.setOriginalTotal(new BigDecimal("2900.50"));
        item.setDiscountAmount(BigDecimal.ZERO);
        item.setPriceSource(com.utn.corralon.features.pricing.engine.PriceSource.RETAIL);
        order.setItemsOriginalTotal(new BigDecimal("2900.50"));
        order.setPromotionsDiscountTotal(BigDecimal.ZERO);
        order.setTotal(new BigDecimal("2900.50"));

        RenderedEmail email = renderer.purchaseConfirmed("Ana", order, PAID_AT);

        assertThat(email.text()).contains("Subtotal sin descuentos: $ 2.900,50").contains("Total: $ 2.900,50")
                .doesNotContain("Descuentos:").doesNotContain("Promo");
        assertThat(email.html()).doesNotContain("Descuentos");
    }

    @Test
    void historicalOrder_withoutBreakdown_isRenderedExactlyAsBefore() {
        RenderedEmail email = renderer.purchaseConfirmed("Ana", order(DeliveryType.PICKUP, OrderStatus.PAID), PAID_AT);

        assertThat(email.text()).contains("Precio unitario: $ 1.450,25").contains("Subtotal: $ 2.900,50")
                .contains("Total: $ 4.350,50")
                .doesNotContain("Precio de lista").doesNotContain("sin descuentos").doesNotContain("Descuentos");
        assertThat(email.html()).contains("Precio unit.").doesNotContain("Precio de lista");
    }

    @Test
    void orderReceived_alsoShowsTheDiscountAndTheTotals() {
        RenderedEmail email = renderer.orderReceived("Ana", orderWithTwoForOne());

        assertCleanRender(email);
        assertThat(email.text()).contains("Promo «Fin de semana» (2x1): −$ 10.000,00")
                .contains("Subtotal sin descuentos: $ 30.000,00").contains("Total: $ 20.000,00");
        assertThat(email.html()).contains("Promo «Fin de semana» (2x1)").contains("Subtotal sin descuentos");
    }

}
