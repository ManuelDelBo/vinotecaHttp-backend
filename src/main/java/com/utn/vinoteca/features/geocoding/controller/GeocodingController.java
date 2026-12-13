package com.utn.vinoteca.features.geocoding.controller;

import com.utn.vinoteca.features.geocoding.dto.GeocodingResponseDTO;
import com.utn.vinoteca.features.geocoding.service.GeocodingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * Intermediario con el proveedor de mapas. Requiere sesion y poder crear o editar direcciones. El frontend decide cuando
 * consultar (con espera entre teclas y un minimo de caracteres): el servidor no autocompleta por su cuenta.
 */
@RestController
@RequestMapping("/api/geocoding")
@RequiredArgsConstructor
@Tag(name = "Geocoding", description = "Busqueda de direcciones y direccion de un punto")
public class GeocodingController {

    private final GeocodingService geocodingService;

    @GetMapping("/search")
    @PreAuthorize("hasAnyAuthority('ADDRESS_CREATE', 'ADDRESS_UPDATE')")
    @Operation(summary = "Buscar direcciones", description = "q: 3 a 200 caracteres; limit: 1 a 8 (por defecto 5)")
    public ResponseEntity<GeocodingResponseDTO> search(@RequestParam("q") String query,
                                                       @RequestParam(required = false) Integer limit,
                                                       Authentication authentication) {
        return privately(geocodingService.search(authentication.getName(), query, limit));
    }

    @GetMapping("/autocomplete")
    @PreAuthorize("hasAnyAuthority('ADDRESS_CREATE', 'ADDRESS_UPDATE')")
    @Operation(summary = "Sugerencias de direcciones mientras se escribe",
            description = "q: 3 a 200 caracteres; limit: 1 a 8 (por defecto 5). Solo Argentina, primero Mar del Plata; "
                    + "con una localidad despues de una coma se busca en esa zona")
    public ResponseEntity<GeocodingResponseDTO> autocomplete(@RequestParam("q") String query,
                                                             @RequestParam(required = false) Integer limit,
                                                             Authentication authentication) {
        return privately(geocodingService.autocomplete(authentication.getName(), query, limit));
    }

    @GetMapping("/reverse")
    @PreAuthorize("hasAnyAuthority('ADDRESS_CREATE', 'ADDRESS_UPDATE')")
    @Operation(summary = "Direccion de un punto")
    public ResponseEntity<GeocodingResponseDTO> reverse(@RequestParam("lat") BigDecimal latitude,
                                                        @RequestParam("lon") BigDecimal longitude,
                                                        Authentication authentication) {
        return privately(geocodingService.reverse(authentication.getName(), latitude, longitude));
    }

    /** Son datos de domicilio: ni el navegador ni intermediarios los guardan. */
    private static ResponseEntity<GeocodingResponseDTO> privately(GeocodingResponseDTO body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
