package com.utn.corralon.features.product.specification;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Filtros y orden de un listado de productos. Todo es opcional: una lista vacia o un valor nulo no filtra.
 * Dentro de un grupo (categorias, marcas, proveedores) alcanza con coincidir con uno; entre grupos, con todos.
 *
 * @param ids      solo estos productos (las paginas de ofertas piden los suyos)
 * @param minPrice sobre el precio "desde" que se muestra en la tarjeta
 * @param order    price-asc, price-desc, name-asc o name-desc; cualquier otro valor es el predeterminado (nombre)
 */
public record ProductListingFilter(String name, List<UUID> categoryIds, List<UUID> brandIds, List<UUID> supplierIds,
                                   List<UUID> ids, BigDecimal minPrice, BigDecimal maxPrice, boolean inStock,
                                   String order) {
}
