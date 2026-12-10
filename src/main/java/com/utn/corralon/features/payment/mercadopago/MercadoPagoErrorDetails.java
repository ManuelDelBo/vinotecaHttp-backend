package com.utn.corralon.features.payment.mercadopago;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resume una respuesta de error de Mercado Pago para el log. Es una lista blanca: solo codigos, tipos, nombres de campos
 * de la solicitud y el identificador de la solicitud. Los textos libres ({@code message}, {@code description}) y los
 * valores nunca salen. Acepta el formato de Orders API ({@code errors[]}) y el clasico ({@code cause[]}).
 */
final class MercadoPagoErrorDetails {

    private static final int MAX_ENTRIES = 10;

    private static final Pattern CODE = Pattern.compile("[A-Za-z][A-Za-z_]{1,59}|[0-9]{1,6}");
    private static final Pattern REQUEST_ID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}|[0-9a-fA-F]{16,64}");
    private static final Pattern PATH = Pattern.compile("[a-z_]+(?:\\[[0-9]{1,3}])?(?:\\.(?:[a-z_]+|[0-9]{1,3})(?:\\[[0-9]{1,3}])?)*");

    /** Nombres que pueden aparecer en la solicitud: cualquier otra palabra se descarta. */
    private static final Set<String> FIELDS = Set.of("type", "processing_mode", "capture_mode", "external_reference",
            "external_code", "total_amount", "expiration_time", "items", "title", "quantity", "unit_price", "config",
            "online", "success_url", "failure_url", "pending_url", "auto_return", "callback_url", "payment_method",
            "not_allowed_types", "not_allowed_ids", "installments", "currency", "description", "payer", "email",
            "transactions", "payments", "amount", "marketplace", "marketplace_fee", "integration_data",
            "application_id", "category_id", "picture_url");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private MercadoPagoErrorDetails() {
    }

    static String describe(byte[] body, String requestId) {
        String id = requestId != null && REQUEST_ID.matcher(requestId).matches() ? " requestId=" + requestId : "";
        try {
            JsonNode root = JSON.readTree(body);
            List<String> entries = new ArrayList<>();

            add(entries, root);
            for (JsonNode error : list(root.path("errors"))) {
                add(entries, error);
                list(error.path("cause")).forEach(cause -> add(entries, cause));
            }
            list(root.path("cause")).forEach(cause -> add(entries, cause));

            return (entries.isEmpty() ? "sin codigo de error" : "errores=" + entries) + id;
        } catch (RuntimeException e) {
            return "cuerpo de error ilegible" + id;
        }
    }

    private static void add(List<String> entries, JsonNode node) {
        if (entries.size() >= MAX_ENTRIES) {
            return;
        }
        List<String> parts = new ArrayList<>();
        String code = code(node.path("code"));
        if (code != null) {
            parts.add("codigo=" + code);
        }
        String type = code(node.path("type"));
        if (type == null) {
            type = code(node.path("error"));
        }
        if (type != null) {
            parts.add("tipo=" + type);
        }

        Set<String> fields = new LinkedHashSet<>();
        collectFields(fields, node.path("field"));
        list(node.path("details")).forEach(detail -> collectFields(fields, detail));
        if (!fields.isEmpty()) {
            parts.add("campos=" + String.join(",", fields));
        }
        if (!parts.isEmpty()) {
            entries.add(String.join(" ", parts));
        }
    }

    /** Un arreglo, o un unico objeto o texto donde se esperaba un arreglo. */
    private static List<JsonNode> list(JsonNode node) {
        List<JsonNode> items = new ArrayList<>();
        if (node.isArray()) {
            node.forEach(items::add);
        } else if (!node.isMissingNode() && !node.isNull()) {
            items.add(node);
        }
        return items;
    }

    private static String code(JsonNode node) {
        String value = node.isString() ? node.stringValue() : node.isNumber() ? node.toString() : null;
        return value != null && CODE.matcher(value).matches() ? value : null;
    }

    private static void collectFields(Set<String> fields, JsonNode node) {
        if (!node.isString()) {
            return;
        }
        Matcher matcher = PATH.matcher(node.stringValue());
        while (matcher.find() && fields.size() < MAX_ENTRIES) {
            if (isRequestPath(matcher.group())) {
                fields.add(matcher.group());
            }
        }
    }

    private static boolean isRequestPath(String path) {
        for (String segment : path.split("\\.")) {
            String name = segment.replaceAll("\\[[0-9]+]", "");
            if (!FIELDS.contains(name) && !name.matches("[0-9]+")) {
                return false;
            }
        }
        return true;
    }
}
