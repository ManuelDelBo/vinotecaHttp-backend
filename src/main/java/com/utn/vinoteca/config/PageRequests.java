package com.utn.vinoteca.config;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Pagina pedida por el cliente (page y size) con el orden que decide el listado. Se ignora el sort recibido para que
 * no se pueda ordenar por cualquier propiedad de la entidad, y el tamano se limita.
 */
public final class PageRequests {

    public static final int MAX_SIZE = 100;

    private PageRequests() {
    }

    public static Pageable of(Pageable requested, Sort sort) {
        return PageRequest.of(requested.getPageNumber(), Math.min(requested.getPageSize(), MAX_SIZE), sort);
    }
}
