package com.utn.corralon.features.user.dto;

import com.utn.corralon.features.auth.Roles;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserResponseDTO {

    private UUID externalId;
    private String email;
    private String name;
    private String lastName;
    private List<Roles> roles;
    private Boolean active;
    /** true si el correo ya fue verificado. */
    private Boolean emailVerified;
    /** VERIFIED, PENDING (enlace vigente) o LINK_EXPIRED (enlace vencido, la cuenta sigue existiendo). */
    private VerificationStatus verificationStatus;
    /** Direccion nueva pendiente de confirmar (solo en el perfil propio y al pedir un cambio). */
    private String pendingEmail;
    /**
     * Fecha de nacimiento: SOLO en el perfil propio (GET y PUT /api/users/me). Los listados, el detalle
     * por id, el registro y el resto de las respuestas la dejan en null y no la serializan.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private LocalDate birthDate;
}
