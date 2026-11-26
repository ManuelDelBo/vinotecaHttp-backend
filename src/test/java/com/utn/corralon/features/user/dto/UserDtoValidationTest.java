package com.utn.corralon.features.user.dto;

import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.entity.UserEntity;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * VAL-02. Reglas de datos de usuario en el alta por administrador, en el
 * perfil y en la entidad.
 */
class UserDtoValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @Test
    void userRequest_whenValid_shouldHaveNoViolations() {
        assertThat(invalidFields(validUserRequest())).isEmpty();
    }

    @Test
    void userRequest_shouldRejectPasswordShorterThan8() {
        UserRequestDTO dto = validUserRequest();
        dto.setPassword("1234567");

        assertThat(invalidFields(dto)).containsExactly("password");
    }

    @Test
    void userRequest_shouldRejectInvalidEmailAndShortNames() {
        UserRequestDTO dto = validUserRequest();
        dto.setEmail("sin-arroba");
        dto.setName("A");
        dto.setLastName(" ");

        assertThat(invalidFields(dto)).containsExactlyInAnyOrder("email", "name", "lastName");
    }

    @Test
    void userRequest_shouldRequireRole() {
        UserRequestDTO dto = validUserRequest();
        dto.setRole(null);

        assertThat(invalidFields(dto)).containsExactly("role");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ana@test.com",
            "ana.lopez@gmail.com",
            "ana_lopez-2@sub.dominio.com.ar"
    })
    void email_shouldAcceptCommonAddresses_inEveryPlaceItIsValidated(String email) {
        UserRequestDTO request = validUserRequest();
        request.setEmail(email);

        UserProfileUpdateDTO profile = UserProfileUpdateDTO.builder()
                .name("Ana").lastName("Lopez").email(email).birthDate(java.time.LocalDate.of(1990, 5, 20)).build();

        UserEntity entity = UserEntity.builder().email(email).build();

        assertThat(invalidFields(request)).isEmpty();
        assertThat(invalidFields(profile)).isEmpty();
        assertThat(invalidFields(entity)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ana.test.com", "ana lopez@test.com", "@test.com", "ana@"})
    void email_shouldRejectMalformedAddresses_inEveryPlaceItIsValidated(String email) {
        UserRequestDTO request = validUserRequest();
        request.setEmail(email);

        UserProfileUpdateDTO profile = UserProfileUpdateDTO.builder()
                .name("Ana").lastName("Lopez").email(email).birthDate(java.time.LocalDate.of(1990, 5, 20)).build();

        UserEntity entity = UserEntity.builder().email(email).build();

        assertThat(invalidFields(request)).containsExactly("email");
        assertThat(invalidFields(profile)).containsExactly("email");
        assertThat(invalidFields(entity)).containsExactly("email");
    }

    private UserRequestDTO validUserRequest() {
        return UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email("empleado@test.com")
                .name("Ana")
                .lastName("Lopez")
                .password("clave12345")
                .role(Roles.ROLE_EMPLOYEE)
                .build();
    }

    private <T> Set<String> invalidFields(T target) {
        return validator.validate(target).stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }
}
