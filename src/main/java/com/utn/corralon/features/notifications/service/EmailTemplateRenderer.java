package com.utn.corralon.features.notifications.service;

import com.utn.corralon.features.auth.PasswordResetTokenService;
import com.utn.corralon.features.notifications.dto.CampaignEmailContent;
import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.offer_product.dto.OfferProductResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.orderItem.dto.OrderItemResponseDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Arma los correos en espanol a partir de las plantillas de src/main/resources/mail.
 *
 * Cada correo tiene una version HTML (con el aspecto del frontend) y una de texto
 * plano. Las plantillas HTML escapan automaticamente los datos del usuario
 * (nombres, productos, motivos), asi que un nombre con etiquetas no se interpreta.
 */
@Component
public class EmailTemplateRenderer {

    /** Marca que se muestra en los correos (la misma de la web). */
    static final String BRAND = "Vinoteca";
    static final String BRAND_SUFFIX = "HTTP";

    private static final Locale ES_AR = Locale.of("es", "AR");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", ES_AR);

    private final TemplateEngine htmlEngine = engine(TemplateMode.HTML, ".html");
    private final TemplateEngine textEngine = engine(TemplateMode.TEXT, ".txt");
    private final String frontendUrl;

    public EmailTemplateRenderer(@Value("${app.frontend-url:http://localhost:4200}") String frontendUrl) {
        this.frontendUrl = frontendUrl.endsWith("/")
                ? frontendUrl.substring(0, frontendUrl.length() - 1)
                : frontendUrl;
    }

    /** Un correo listo para enviar. */
    public record RenderedEmail(String subject, String html, String text) {
    }

    /**
     * Una linea del pedido para el correo. En pedidos con desglose: {@code listPrice} (precio de lista unitario),
     * {@code discount} (descuento total de la linea, ya formateado y solo si hay) y {@code promotion} ("Promo «X» (2x1)" o
     * "Precio mayorista"); {@code subtotal} es siempre el importe final de la linea. En pedidos historicos esos tres
     * quedan vacios y se muestra el precio unitario guardado, como hasta ahora.
     */
    public record ItemView(String name, String detail, int quantity, String unitPrice, String subtotal,
                           String listPrice, String discount, String promotion, boolean hasDiscount) {
    }

    public record OrderView(String number, String createdAt, String expiresAt, String statusLabel,
                            String deliveryLabel, String deliveryDetail, List<ItemView> items,
                            String total, String url,
                            boolean breakdown, String itemsOriginal, String discounts, boolean hasDiscounts) {
    }

    // ------------------------------------------------------------------ correos

    public RenderedEmail welcome(String name) {
        Context ctx = base(name);
        ctx.setVariable("catalogUrl", frontendUrl + "/products");

        return render("bienvenida", "Te damos la bienvenida a " + brand(), "Tu cuenta ya está lista.", ctx);
    }

    public RenderedEmail passwordChanged(String name, LocalDateTime changedAt) {
        Context ctx = base(name);
        ctx.setVariable("changedAt", DATE_TIME.format(changedAt));

        return render("contrasena-cambiada", "Cambiaste tu contraseña",
                "Te avisamos que tu contraseña se modificó.", ctx);
    }

    /** Enlace para elegir una contrasena nueva (vence segun PasswordResetTokenService.VALIDITY). */
    public RenderedEmail passwordReset(String name, String resetLink) {
        Context ctx = base(name);
        ctx.setVariable("resetUrl", resetLink);
        ctx.setVariable("validityMinutes", PasswordResetTokenService.VALIDITY.toMinutes());

        return render("recuperar-contrasena", "Restablecé tu contraseña en " + brand(),
                "Elegí una contraseña nueva para tu cuenta.", ctx);
    }

    /** Verificacion del registro: el correo hace tambien de bienvenida. */
    public RenderedEmail emailVerification(String name, String verificationLink) {
        Context ctx = base(name);
        ctx.setVariable("verifyUrl", verificationLink);
        ctx.setVariable("validityHours", 24);

        return render("verificar-correo", "Confirmá tu dirección de correo en " + brand(),
                "Un último paso para activar tu cuenta.", ctx);
    }

    /** Confirmacion de un cambio de direccion: se envia a la direccion nueva. */
    public RenderedEmail emailChangeConfirmation(String name, String newEmail, String confirmationLink) {
        Context ctx = base(name);
        ctx.setVariable("confirmUrl", confirmationLink);
        ctx.setVariable("newEmail", newEmail);
        ctx.setVariable("validityHours", 24);

        return render("confirmar-cambio-correo", "Confirmá tu nuevo correo en " + brand(),
                "Confirmá la nueva dirección de tu cuenta.", ctx);
    }

    public RenderedEmail orderReceived(String name, OrderResponseDTO order) {
        Context ctx = base(name);
        OrderView view = view(order);
        ctx.setVariable("order", view);

        return render("pedido-recibido", "Recibimos tu pedido " + view.number(),
                "Tenés tiempo hasta " + (view.expiresAt() == null ? "el vencimiento" : view.expiresAt()) + " para pagarlo.", ctx);
    }

    /**
     * Compra confirmada. Todo sale de los datos guardados del pedido; la fecha de compra es la de
     * aprobacion del pago ({@code paidAt}) y, si faltara, la de creacion del pedido.
     */
    public RenderedEmail purchaseConfirmed(String name, OrderResponseDTO order, LocalDateTime paidAt) {
        Context ctx = base(name);
        OrderView view = view(order);
        ctx.setVariable("order", view);
        ctx.setVariable("purchaseDate", paidAt != null ? DATE_TIME.format(paidAt) : view.createdAt());
        ctx.setVariable("subtotal", subtotal(order));

        return render("compra-confirmada", "Compra confirmada: pedido " + view.number(),
                "Acreditamos el pago de tu pedido " + view.number() + ".", ctx);
    }

    public RenderedEmail orderStatusChanged(String name, OrderResponseDTO order, String newStatus) {
        Context ctx = base(name);
        OrderView view = view(order);
        ctx.setVariable("order", view);
        ctx.setVariable("newStatus", statusLabel(newStatus));

        return render("estado-pedido", "Actualizamos tu pedido " + view.number(),
                "El estado de tu pedido cambió.", ctx);
    }

    public RenderedEmail orderCancelled(String name, OrderResponseDTO order, String reason) {
        Context ctx = base(name);
        OrderView view = view(order);
        ctx.setVariable("order", view);
        ctx.setVariable("reason", reason == null || reason.isBlank() ? "El pedido fue cancelado." : reason);
        ctx.setVariable("catalogUrl", frontendUrl + "/products");

        return render("pedido-cancelado", "Tu pedido " + view.number() + " fue cancelado",
                "El stock reservado se liberó.", ctx);
    }

    public RenderedEmail promotion(String name, OfferResponseDTO offer) {
        Context ctx = base(name);
        ctx.setVariable("offerName", offer.name());
        ctx.setVariable("discount", offer.discountPercentage() == null
                ? "" : offer.discountPercentage().stripTrailingZeros().toPlainString());
        ctx.setVariable("validFrom", offer.startDate() == null ? "" : DATE_TIME.format(offer.startDate()));
        ctx.setVariable("validUntil", offer.endDate() == null ? "" : DATE_TIME.format(offer.endDate()));

        List<String> prices = new ArrayList<>();
        if (offer.offerProducts() != null) {
            for (OfferProductResponseDTO product : offer.offerProducts()) {
                prices.add(money(product.discountedPrice()));
            }
        }
        ctx.setVariable("discountedPrices", prices);
        ctx.setVariable("catalogUrl", frontendUrl + "/products");

        return render("promocion", "Nueva promoción: " + offer.name(), "Tenemos una promoción para vos.", ctx);
    }

    public RenderedEmail campaign(String name, CampaignEmailContent campaign) {
        Context ctx = base(name);
        ctx.setVariable("campaignName", campaign.name());
        ctx.setVariable("description", campaign.shortDescription() == null ? "" : campaign.shortDescription());
        ctx.setVariable("campaignUrl", frontendUrl + "/campaigns/" + campaign.slug());

        return render("campana", campaign.name(), "Tenemos novedades para vos.", ctx);
    }

    // ------------------------------------------------------------------ interno

    private RenderedEmail render(String template, String subject, String preheader, Context ctx) {
        ctx.setVariable("subject", subject);
        ctx.setVariable("preheader", preheader);

        return new RenderedEmail(subject, htmlEngine.process(template, ctx), textEngine.process(template, ctx).strip());
    }

    private Context base(String name) {
        Context ctx = new Context(ES_AR);
        ctx.setVariable("name", name == null || name.isBlank() ? "" : name.trim());
        ctx.setVariable("brand", BRAND);
        ctx.setVariable("brandSuffix", BRAND_SUFFIX);
        ctx.setVariable("homeUrl", frontendUrl);
        return ctx;
    }

    private String brand() {
        return BRAND + " " + BRAND_SUFFIX;
    }

    private OrderView view(OrderResponseDTO order) {
        List<ItemView> items = new ArrayList<>();

        if (order.getItems() != null) {
            for (OrderItemResponseDTO item : order.getItems()) {
                String name = item.getProductName() == null || item.getProductName().isBlank()
                        ? "Producto" : item.getProductName();
                // Todo sale de lo guardado en el pedido: el subtotal es el importe final; nada se recalcula con unit_price.
                boolean hasBreakdown = item.getOriginalUnitPrice() != null;
                boolean lineDiscount = hasBreakdown && item.getDiscountAmount() != null && item.getDiscountAmount().signum() > 0;

                items.add(new ItemView(
                        name,
                        item.getVariantAttribute() == null ? "" : item.getVariantAttribute(),
                        item.getQuantity() == null ? 0 : item.getQuantity(),
                        money(item.getUnitPrice()),
                        money(item.getSubtotal()),
                        hasBreakdown ? money(item.getOriginalUnitPrice()) : "",
                        lineDiscount ? "−" + money(item.getDiscountAmount()) : "",
                        lineDiscount ? promotionLabel(item) : "",
                        lineDiscount));
            }
        }

        boolean delivery = order.getDeliveryType() != null && "DELIVERY".equals(order.getDeliveryType().name());

        return new OrderView(
                "#" + order.getExternalId().toString().substring(0, 8).toUpperCase(Locale.ROOT),
                order.getCreatedAt() == null ? "" : DATE_TIME.format(order.getCreatedAt()),
                order.getExpiresAt() == null ? null : DATE_TIME.format(order.getExpiresAt()),
                order.getStatus() == null ? "" : statusLabel(order.getStatus().name()),
                delivery ? "Envío a domicilio" : "Retiro en el local",
                delivery ? address(order) : "",
                items,
                money(order.getTotal()),
                frontendUrl + "/orders/" + order.getExternalId(),
                order.getItemsOriginalTotal() != null,
                order.getItemsOriginalTotal() != null ? money(order.getItemsOriginalTotal()) : "",
                order.getPromotionsDiscountTotal() != null ? "−" + money(order.getPromotionsDiscountTotal()) : "",
                order.getPromotionsDiscountTotal() != null && order.getPromotionsDiscountTotal().signum() > 0);
    }

    /** Texto del origen del descuento de una linea. */
    private static String promotionLabel(OrderItemResponseDTO item) {
        if (item.getPriceSource() == null) {
            return "";
        }

        return switch (item.getPriceSource()) {
            case PROMOTION -> "Promo «" + (item.getPromotionName() == null ? "" : item.getPromotionName()) + "»"
                    + (item.getPromotionDetail() == null || item.getPromotionDetail().isBlank()
                            ? "" : " (" + item.getPromotionDetail() + ")");
            case WHOLESALE -> "Precio mayorista";
            case RETAIL -> "";
        };
    }

    /**
     * Subtotal del correo: en pedidos con desglose, la suma a precio de lista (antes de descuentos); en pedidos
     * historicos, la suma de los subtotales guardados (no tenian descuentos: coincide con el total).
     */
    private static String subtotal(OrderResponseDTO order) {
        if (order.getItemsOriginalTotal() != null) {
            return money(order.getItemsOriginalTotal());
        }

        if (order.getItems() == null || order.getItems().isEmpty()) {
            return money(order.getTotal());
        }

        BigDecimal sum = BigDecimal.ZERO;
        for (OrderItemResponseDTO item : order.getItems()) {
            sum = sum.add(item.getSubtotal() == null ? BigDecimal.ZERO : item.getSubtotal());
        }
        return money(sum);
    }

    private static String address(OrderResponseDTO order) {
        StringBuilder text = new StringBuilder();
        append(text, order.getDeliveryStreet());
        append(text, order.getDeliveryStreetNumber());
        if (order.getDeliveryFloor() != null && !order.getDeliveryFloor().isBlank()) {
            text.append(", piso ").append(order.getDeliveryFloor().trim());
        }
        if (order.getDeliveryApartmentNumber() != null && !order.getDeliveryApartmentNumber().isBlank()) {
            text.append(", depto. ").append(order.getDeliveryApartmentNumber().trim());
        }
        if (order.getDeliveryCity() != null && !order.getDeliveryCity().isBlank()) {
            text.append(", ").append(order.getDeliveryCity().trim());
        }
        if (order.getDeliveryZipCode() != null && !order.getDeliveryZipCode().isBlank()) {
            text.append(" (CP ").append(order.getDeliveryZipCode().trim()).append(")");
        }
        return text.toString().trim();
    }

    private static void append(StringBuilder text, String part) {
        if (part != null && !part.isBlank()) {
            if (!text.isEmpty()) {
                text.append(' ');
            }
            text.append(part.trim());
        }
    }

    static String statusLabel(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case "PENDING_PAYMENT" -> "Pendiente de pago";
            case "PAID" -> "Pagado";
            case "CANCELLED" -> "Cancelado";
            default -> status;
        };
    }

    private static String money(BigDecimal amount) {
        if (amount == null) {
            return "";
        }
        return NumberFormat.getCurrencyInstance(ES_AR).format(amount).replace(' ', ' ');
    }

    private static TemplateEngine engine(TemplateMode mode, String suffix) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("mail/");
        resolver.setSuffix(suffix);
        resolver.setTemplateMode(mode);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(true);

        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }
}
