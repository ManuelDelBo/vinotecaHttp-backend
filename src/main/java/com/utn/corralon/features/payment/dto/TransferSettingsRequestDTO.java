package com.utn.corralon.features.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TransferSettingsRequestDTO(
        @NotBlank(message = "El titular es obligatorio.")
        @Size(max = 100, message = "El titular no puede superar 100 caracteres.")
        String holder,

        @NotBlank(message = "El banco es obligatorio.")
        @Size(max = 100, message = "El banco no puede superar 100 caracteres.")
        String bank,

        @NotBlank(message = "El CBU es obligatorio.")
        @Pattern(regexp = "\\d{22}", message = "El CBU debe tener 22 digitos.")
        String cbu,

        @NotBlank(message = "El alias es obligatorio.")
        @Pattern(regexp = "[A-Za-z0-9.-]{6,20}",
                message = "El alias debe tener entre 6 y 20 letras, numeros, puntos o guiones.")
        String alias,

        @NotBlank(message = "El WhatsApp es obligatorio.")
        @Pattern(regexp = "\\+?([ ()-]*\\d){10,15}[ ()-]*", message = "El WhatsApp debe tener entre 10 y 15 digitos.")
        String whatsapp) {

    public TransferSettingsRequestDTO {
        holder = trim(holder);
        bank = trim(bank);
        cbu = cbu == null ? null : cbu.replaceAll("\\s", "");
        alias = trim(alias);
        whatsapp = trim(whatsapp);
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
