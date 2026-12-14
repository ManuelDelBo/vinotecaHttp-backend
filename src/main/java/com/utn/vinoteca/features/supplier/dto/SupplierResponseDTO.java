package com.utn.vinoteca.features.supplier.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class SupplierResponseDTO{
    @NotBlank
    private UUID externalId;
    @NotBlank
    private String name;
    @NotBlank
    private String contact;
    @NotBlank
    private Boolean active;
}
