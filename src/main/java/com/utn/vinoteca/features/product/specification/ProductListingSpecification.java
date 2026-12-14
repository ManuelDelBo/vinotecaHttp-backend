package com.utn.vinoteca.features.product.specification;

import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Filtra y ordena productos en la base, antes de paginar. Lo que depende de las variantes se resuelve con subconsultas
 * (nunca con un join), asi un producto no se repite y el total es exacto.
 */
public final class ProductListingSpecification {

    private ProductListingSpecification() {
    }

    /**
     * @param catalog true en el catalogo publico: solo productos con alguna variante activa y, sea cual sea el orden,
     *                primero los que tienen stock
     */
    public static Specification<ProductEntity> of(ProductListingFilter filter, boolean active, boolean catalog) {
        Specification<ProductEntity> base = Specification
                .where(ProductSpecification.hasName(filter.name()))
                .and(ProductSpecification.isActive(active));

        return base.and((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            addIn(predicates, root.get("category").get("externalId"), filter.categoryIds());
            addIn(predicates, root.get("brand").get("externalId"), filter.brandIds());
            addIn(predicates, root.get("supplier").get("externalId"), filter.supplierIds());
            addIn(predicates, root.get("externalId"), filter.ids());

            if (catalog) {
                predicates.add(hasVariant(root, query, cb, false));
            }
            if (filter.inStock()) {
                predicates.add(hasVariant(root, query, cb, true));
            }
            if (filter.minPrice() != null) {
                predicates.add(cb.greaterThanOrEqualTo(fromPrice(root, query, cb), filter.minPrice()));
            }
            if (filter.maxPrice() != null) {
                predicates.add(cb.lessThanOrEqualTo(fromPrice(root, query, cb), filter.maxPrice()));
            }

            // La consulta del total no se ordena.
            if (query != null && !Long.class.equals(query.getResultType())) {
                query.orderBy(orders(filter.order(), catalog, root, query, cb));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        });
    }

    private static List<Order> orders(String order, boolean catalog, Root<ProductEntity> root,
                                      CriteriaQuery<?> query, CriteriaBuilder cb) {
        List<Order> orders = new ArrayList<>();
        String chosen = order == null ? "" : order;

        if (catalog) {
            orders.add(cb.asc(cb.selectCase().when(hasVariant(root, query, cb, true), 0).otherwise(1)));
        }
        if (chosen.startsWith("price-")) {
            // Sin precio va siempre al final, en cualquiera de las dos direcciones.
            orders.add(cb.asc(cb.selectCase().when(cb.isNull(fromPrice(root, query, cb)), 1).otherwise(0)));
            Expression<BigDecimal> price = fromPrice(root, query, cb);
            orders.add("price-desc".equals(chosen) ? cb.desc(price) : cb.asc(price));
        }
        orders.add("name-desc".equals(chosen) ? cb.desc(root.get("name")) : cb.asc(root.get("name")));
        // El id desempata: sin el, dos productos iguales podrian repetirse o perderse entre paginas.
        orders.add(cb.asc(root.get("id")));

        return orders;
    }

    private static void addIn(List<Predicate> predicates, Expression<UUID> value, List<UUID> accepted) {
        if (accepted != null && !accepted.isEmpty()) {
            predicates.add(value.in(accepted));
        }
    }

    /** Alguna variante activa; con {@code inStock}, ademas con unidades. */
    private static Predicate hasVariant(Root<ProductEntity> root, CriteriaQuery<?> query, CriteriaBuilder cb,
                                        boolean inStock) {
        Subquery<Integer> subquery = query.subquery(Integer.class);
        Root<ProductVariantEntity> variant = subquery.from(ProductVariantEntity.class);
        List<Predicate> predicates = activeVariantsOf(root, variant, cb);

        if (inStock) {
            predicates.add(cb.greaterThan(variant.get("stock"), 0));
        }

        return cb.exists(subquery.select(cb.literal(1)).where(predicates.toArray(Predicate[]::new)));
    }

    /** El mismo precio "desde" de ProductMapper: la variante mas barata con stock y, si ninguna tiene, la mas barata. */
    private static Expression<BigDecimal> fromPrice(Root<ProductEntity> root, CriteriaQuery<?> query,
                                                    CriteriaBuilder cb) {
        return cb.coalesce(cheapest(root, query, cb, true), cheapest(root, query, cb, false));
    }

    private static Subquery<BigDecimal> cheapest(Root<ProductEntity> root, CriteriaQuery<?> query, CriteriaBuilder cb,
                                                 boolean inStock) {
        Subquery<BigDecimal> subquery = query.subquery(BigDecimal.class);
        Root<ProductVariantEntity> variant = subquery.from(ProductVariantEntity.class);
        List<Predicate> predicates = activeVariantsOf(root, variant, cb);

        predicates.add(cb.greaterThan(variant.get("price"), BigDecimal.ZERO));
        if (inStock) {
            predicates.add(cb.greaterThan(variant.get("stock"), 0));
        }

        Expression<BigDecimal> price = variant.get("price");

        return subquery.select(cb.min(price)).where(predicates.toArray(Predicate[]::new));
    }

    private static List<Predicate> activeVariantsOf(Root<ProductEntity> product, Root<ProductVariantEntity> variant,
                                                    CriteriaBuilder cb) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(variant.get("product"), product));
        predicates.add(cb.isTrue(variant.get("active")));
        return predicates;
    }
}
