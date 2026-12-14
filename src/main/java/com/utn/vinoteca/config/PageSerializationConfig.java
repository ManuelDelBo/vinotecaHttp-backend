package com.utn.vinoteca.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

import static org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO;

/**
 * Las paginas (listados de campanas y promociones) se serializan con un formato estable
 * ({@code content} + {@code page}) en lugar de exponer la implementacion interna de {@code PageImpl}.
 */
@Configuration
@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)
public class PageSerializationConfig {
}
