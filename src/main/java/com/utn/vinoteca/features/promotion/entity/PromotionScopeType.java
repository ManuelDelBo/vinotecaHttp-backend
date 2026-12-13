package com.utn.vinoteca.features.promotion.entity;

/**
 * Alcances DINAMICOS de una promocion. Las variantes puntuales no son un alcance de esta tabla: viven en
 * {@code promotion_variants} (alli tambien esta el precio de FIXED_PRICE).
 */
public enum PromotionScopeType {

    /** Todas las variantes activas del producto, incluidas las que se creen despues. */
    PRODUCT,

    /** Todas las variantes activas de los productos activos de la categoria, hoy y en el futuro. */
    CATEGORY,

    /** Todas las variantes activas de los productos activos de la marca, hoy y en el futuro. */
    BRAND
}
