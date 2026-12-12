package com.utn.corralon.features.order.dto;

import com.utn.corralon.exception.BadRequestException;

import java.time.LocalDate;

/**
 * Filtros y orden de los listados de gestion de pedidos.
 *
 * @param search numero de pedido (o parte) o nombre y apellido del cliente
 * @param from   primer dia incluido (fecha de Argentina), o null
 * @param to     ultimo dia incluido (fecha de Argentina), o null
 * @param order  newest (por defecto), oldest, total_desc o total_asc; un valor desconocido se ignora
 */
public record OrderListingFilter(String search, LocalDate from, LocalDate to, String order) {

    public static final int MAX_SEARCH_LENGTH = 100;

    public OrderListingFilter {
        search = search == null || search.isBlank() ? null : search.trim();
        if (search != null && search.length() > MAX_SEARCH_LENGTH) {
            throw new BadRequestException("La busqueda no puede superar los " + MAX_SEARCH_LENGTH + " caracteres.");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BadRequestException("La fecha 'desde' no puede ser posterior a la fecha 'hasta'.");
        }
    }

    public static OrderListingFilter none() {
        return new OrderListingFilter(null, null, null, null);
    }
}
