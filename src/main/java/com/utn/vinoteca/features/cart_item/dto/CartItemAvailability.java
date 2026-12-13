package com.utn.vinoteca.features.cart_item.dto;

/**
 * Estado de un item del carrito respecto de la venta. Se calcula en cada
 * lectura del carrito: una variante puede desactivarse o quedarse sin stock
 * despues de haber sido agregada.
 */
public enum CartItemAvailability {

    /** Se puede comprar con la cantidad cargada. */
    AVAILABLE,

    /** La variante fue deshabilitada. */
    VARIANT_INACTIVE,

    /** El producto de la variante fue deshabilitado. */
    PRODUCT_INACTIVE,

    /** La variante esta activa pero no tiene stock. */
    OUT_OF_STOCK,

    /** Hay stock, pero menos que la cantidad cargada en el carrito. */
    INSUFFICIENT_STOCK
}
