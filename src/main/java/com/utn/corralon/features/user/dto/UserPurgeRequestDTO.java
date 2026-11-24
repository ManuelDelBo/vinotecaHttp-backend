package com.utn.corralon.features.user.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Confirmacion de la eliminacion definitiva: debe repetir el correo exacto de la cuenta. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class UserPurgeRequestDTO {

    @NotBlank
    private String confirmEmail;
}
