package com.utn.vinoteca.features.order.specification;

import com.utn.vinoteca.features.order.dto.OrderListingFilter;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Filtros y orden de los listados de gestion de pedidos, resueltos en la base antes de paginar. */
public final class OrderListingSpecification {

    /** Largo del numero de pedido que muestran las pantallas. */
    private static final int SHOWN_NUMBER_LENGTH = 8;
    private static final Pattern HEXADECIMAL = Pattern.compile("[0-9a-f]{1,32}");

    private OrderListingSpecification() {
    }

    /** El id desempata para que las paginas no se solapen. */
    public static Sort sort(String order) {
        Sort.Order newest = Sort.Order.desc("createdAt");
        return switch (order == null ? "" : order) {
            case "oldest" -> Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
            case "total_desc" -> Sort.by(Sort.Order.desc("total"), newest, Sort.Order.desc("id"));
            case "total_asc" -> Sort.by(Sort.Order.asc("total"), newest, Sort.Order.desc("id"));
            default -> Sort.by(newest, Sort.Order.desc("id"));
        };
    }

    /**
     * @param userExternalId limita a los pedidos de ese cliente; null para todos
     */
    public static Specification<OrderEntity> of(OrderListingFilter filter, UUID userExternalId) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (userExternalId != null) {
                predicates.add(cb.equal(root.get("user").get("externalId"), userExternalId));
            }
            // Las fechas se guardan en hora de Argentina: el dia va de las 00:00 a antes de las 00:00 del siguiente.
            if (filter.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.from().atStartOfDay()));
            }
            if (filter.to() != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), filter.to().plusDays(1).atStartOfDay()));
            }
            if (filter.search() != null) {
                predicates.add(matching(filter.search(), root, cb));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /**
     * Con «#» se busca solo por numero. Sin «#» se busca por cliente y, si lo escrito parece un numero de pedido
     * (hexadecimal con algun digito, o de seis o mas caracteres), tambien por numero.
     */
    private static Predicate matching(String search, Root<OrderEntity> root, CriteriaBuilder cb) {
        boolean onlyNumber = search.startsWith("#");
        String hex = search.replace("#", "").replace("-", "").trim().toLowerCase(Locale.ROOT);
        boolean looksLikeNumber = HEXADECIMAL.matcher(hex).matches()
                && (onlyNumber || hex.length() >= 6 || hex.chars().anyMatch(Character::isDigit));

        List<Predicate> options = new ArrayList<>();

        if (looksLikeNumber) {
            // El identificador se guarda en binario: se compara su forma hexadecimal. Hasta ocho caracteres se
            // busca en el numero que se ve en pantalla; con mas, en el identificador completo.
            Expression<String> stored = cb.lower(cb.function("hex", String.class, root.get("externalId")));
            if (hex.length() <= SHOWN_NUMBER_LENGTH) {
                stored = cb.substring(stored, 1, SHOWN_NUMBER_LENGTH);
            }
            options.add(cb.like(stored, "%" + hex + "%"));
        }

        if (!onlyNumber) {
            // Cada palabra en el nombre o en el apellido. La intercalacion de la base ignora mayusculas y acentos.
            Path<Object> user = root.get("user");
            List<Predicate> words = new ArrayList<>();
            for (String word : search.split("\\s+")) {
                String pattern = "%" + word.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                words.add(cb.or(
                        cb.like(user.get("name"), pattern, '!'),
                        cb.like(user.get("lastName"), pattern, '!')));
            }
            options.add(cb.and(words.toArray(Predicate[]::new)));
        }

        // Sin ninguna forma de coincidir (por ejemplo «#hola») no hay resultados.
        return cb.or(options.toArray(Predicate[]::new));
    }
}
