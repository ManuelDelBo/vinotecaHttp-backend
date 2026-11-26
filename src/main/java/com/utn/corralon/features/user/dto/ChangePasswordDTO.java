package com.utn.corralon.features.user.dto;

import com.utn.corralon.validation.PasswordPolicy;
import com.utn.corralon.validation.Utf8MaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Cambio de contrasena del usuario autenticado. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ChangePasswordDTO {

    @NotBlank(message = "Current password is required")
    private String currentPassword;

    @NotBlank(message = "New password is required")
    @Size(min = UserValidationRules.PASSWORD_MIN, max = UserValidationRules.PASSWORD_MAX,
            message = "Password must have between 8 and 72 characters")
    @Utf8MaxBytes(max = UserValidationRules.PASSWORD_MAX_BYTES,
            message = "Password must not exceed 72 bytes (accented characters take more than one)")
    @PasswordPolicy
    private String newPassword;
}
