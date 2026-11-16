package com.utn.corralon.features.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.*;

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
}
