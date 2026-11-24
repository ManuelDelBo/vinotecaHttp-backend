package com.utn.corralon.features.user.dto;

import com.utn.corralon.features.auth.Roles;
import lombok.*;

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
}
