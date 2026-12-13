package com.utn.vinoteca.features.productVariant.specification;

import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Filtros y orden de la pantalla de stock (solo variantes activas), resueltos en la base antes de paginar. */
public final class StockListingSpecification {

    private StockListingSpecification() {
    }

    /**
     * @param search texto contenido en el nombre del producto o en el atributo
     * @param idPart parte del identificador de la variante
     * @param sort   "desc" ordena el stock de mayor a menor; cualquier otro valor, de menor a mayor
     * @param lowStockThreshold con estas unidades o menos, el stock es bajo (configuracion general)
     */
    public static Specification<ProductVariantEntity> of(String search, String idPart, UUID categoryId, UUID brandId,
                                                         UUID supplierId, String sort,
                                                         int lowStockThreshold) {
        return (root, query, cb) -> {
            boolean counting = Long.class.equals(query.getResultType());
            // Al leer las filas se traen juntos el producto y sus datos (una sola consulta).
            Join<Object, Object> product = counting ? root.join("product") : fetch(root, "product");
            if (!counting) {
                product.fetch("category");
                product.fetch("brand");
                product.fetch("supplier");
            }

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("active")));

            if (search != null && !search.isBlank()) {
                String pattern = contains(search.trim().toLowerCase(Locale.ROOT));
                predicates.add(cb.or(
                        cb.like(cb.lower(product.get("name")), pattern, '!'),
                        cb.like(cb.lower(root.get("attribute")), pattern, '!')));
            }
            if (idPart != null && !idPart.isBlank()) {
                // El identificador se guarda en binario: se compara su forma hexadecimal, sin guiones.
                String hex = idPart.trim().replace("-", "").toLowerCase(Locale.ROOT);
                predicates.add(cb.like(cb.lower(cb.function("hex", String.class, root.get("externalId"))),
                        contains(hex), '!'));
            }
            if (categoryId != null) {
                predicates.add(cb.equal(product.get("category").get("externalId"), categoryId));
            }
            if (brandId != null) {
                predicates.add(cb.equal(product.get("brand").get("externalId"), brandId));
            }
            if (supplierId != null) {
                predicates.add(cb.equal(product.get("supplier").get("externalId"), supplierId));
            }

            if (!counting) {
                Expression<Integer> stock = root.get("stock");
                query.orderBy(
                        // El stock bajo va siempre primero, sea cual sea el orden elegido.
                        cb.asc(cb.selectCase().when(cb.lessThanOrEqualTo(stock, lowStockThreshold), 0).otherwise(1)),
                        "desc".equals(sort) ? cb.desc(stock) : cb.asc(stock),
                        cb.asc(product.get("name")),
                        cb.asc(root.get("attribute")),
                        cb.asc(root.get("id")));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    @SuppressWarnings("unchecked")
    private static Join<Object, Object> fetch(Root<ProductVariantEntity> root, String attribute) {
        // En Hibernate un fetch también es un join.
        return (Join<Object, Object>) (Object) root.fetch(attribute);
    }

    /** Patron "contiene" donde % y _ se buscan como texto. */
    private static String contains(String text) {
        return "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
