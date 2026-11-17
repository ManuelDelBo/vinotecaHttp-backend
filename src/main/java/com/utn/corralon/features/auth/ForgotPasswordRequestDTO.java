package com.utn.corralon.features.auth;

import com.utn.corralon.features.user.dto.UserValidationRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Pedido de recuperacion de contrasena. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ForgotPasswordRequestDTO {

    @NotBlank(message = "Email is required")
    @Size(max = UserValidationRules.EMAIL_MAX, message = "Email must have at most 255 characters")
    private String email;
}
