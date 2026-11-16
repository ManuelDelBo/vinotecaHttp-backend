package com.utn.corralon.features.catalog.dto;

import java.util.UUID;

/**
 * Opcion de filtro del catalogo publico: solo identificador y nombre. No
 * expone datos de gestion (por ejemplo, el contacto de un proveedor).
 */
public record CatalogOptionDTO(
        UUID externalId,
        String name
) {
}
