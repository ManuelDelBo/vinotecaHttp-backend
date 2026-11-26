package com.utn.corralon.features.user.dto;

import jakarta.validation.constraints.Email;
import com.utn.corralon.validation.AdultBirthDate;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.time.LocalDate;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class UserProfileUpdateDTO {

    @NotBlank
    private String name;

    @NotBlank
    private String lastName;

    @NotBlank
    @Email(message = "Email is not valid", regexp = UserValidationRules.EMAIL_REGEX)
    private String email;

    @NotNull(message = "Birth date is required")
    @AdultBirthDate
    private LocalDate birthDate;
}
