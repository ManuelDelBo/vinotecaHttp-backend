package com.utn.corralon.features.auth;

import com.utn.corralon.validation.PasswordPolicy;
import com.utn.corralon.validation.Utf8MaxBytes;
import com.utn.corralon.features.user.dto.UserValidationRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Nueva contrasena, junto con el token recibido por correo. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ResetPasswordRequestDTO {

    @NotBlank(message = "Token is required")
    @Size(max = 2048, message = "Token is too long")
    private String token;

    @NotBlank(message = "New password is required")
    @Size(min = UserValidationRules.PASSWORD_MIN, max = UserValidationRules.PASSWORD_MAX,
            message = "Password must have between 8 and 72 characters")
    @Utf8MaxBytes(max = UserValidationRules.PASSWORD_MAX_BYTES,
            message = "Password must not exceed 72 bytes (accented characters take more than one)")
    @PasswordPolicy
    private String newPassword;
}
