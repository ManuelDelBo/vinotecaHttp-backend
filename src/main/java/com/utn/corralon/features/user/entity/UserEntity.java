package com.utn.corralon.features.user.entity;

import java.time.LocalDate;
import com.utn.corralon.features.address.entity.AddressEntity;
import com.utn.corralon.features.user.dto.UserValidationRules;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "users")
public class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "externalId", nullable = false, unique = true, updatable = false)
    @UuidGenerator
    private UUID externalId;

    @Column(name = "email", nullable = false, unique = true)
    @Email(message = "Email is not valid", regexp = UserValidationRules.EMAIL_REGEX)
    private String email;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "lastName", nullable = false)
    private String lastName;

    @Column(name = "password", nullable = false)
    private String password;

    @Column(name = "active", nullable = false)
    private Boolean active = true;

    @Column(name = "createdAt", nullable = false)
    private LocalDateTime createdAt;

    /** Fecha de nacimiento: dato de calendario (sin hora ni zona horaria). Es obligatoria y de mayor de edad. */
    @Column(name = "birthDate", nullable = false)
    private LocalDate birthDate;

    /**
     * Fecha en que se verifico el correo. Nulo = cuenta pendiente de
     * verificacion: no puede iniciar sesion hasta confirmarlo.
     */
    @Column(name = "emailVerifiedAt")
    private LocalDateTime emailVerifiedAt;

    @OneToMany(mappedBy = "user")
    private List<AddressEntity> addresses;
}