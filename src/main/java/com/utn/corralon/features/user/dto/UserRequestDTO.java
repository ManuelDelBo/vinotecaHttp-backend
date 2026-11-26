package com.utn.corralon.features.user.dto;

import java.time.LocalDate;
import com.utn.corralon.validation.AdultBirthDate;
import com.utn.corralon.validation.PasswordPolicy;
import com.utn.corralon.validation.Utf8MaxBytes;
import com.utn.corralon.features.auth.Roles;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class UserRequestDTO {
    @NotBlank(message = "Email is required")
    @Email(message = "Email is not valid", regexp = UserValidationRules.EMAIL_REGEX)
    @Size(max = UserValidationRules.EMAIL_MAX, message = "Email must have at most 255 characters")
    private String email;

    @NotBlank(message = "Name is required")
    @Size(min = UserValidationRules.NAME_MIN, max = UserValidationRules.NAME_MAX,
            message = "Name must have between 2 and 100 characters")
    private String name;

    @NotBlank(message = "Last name is required")
    @Size(min = UserValidationRules.NAME_MIN, max = UserValidationRules.NAME_MAX,
            message = "Last name must have between 2 and 100 characters")
    private String lastName;

    @NotBlank(message = "Password is required")
    @Size(min = UserValidationRules.PASSWORD_MIN, max = UserValidationRules.PASSWORD_MAX,
            message = "Password must have between 8 and 72 characters")
    @Utf8MaxBytes(max = UserValidationRules.PASSWORD_MAX_BYTES,
            message = "Password must not exceed 72 bytes (accented characters take more than one)")
    @PasswordPolicy
    private String password;

    @NotNull(message = "Birth date is required")
    @AdultBirthDate
    private LocalDate birthDate;

    @NotNull
    private Roles role;
}
