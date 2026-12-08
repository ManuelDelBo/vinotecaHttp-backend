package com.utn.corralon.features.user.service;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.dto.UserSummaryDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Totales de la gestion de usuarios. Se calculan con consultas de conteo en la base (no filtrando
 * una lista en el frontend), para que el numero de «Clientes» sea siempre el de clientes VERIFICADOS.
 */
@Service
@RequiredArgsConstructor
public class UserSummaryService {

    private final CredentialsRepository credentialsRepository;

    @Transactional(readOnly = true)
    public UserSummaryDTO summary() {
        return summary(AppTime.now());
    }

    UserSummaryDTO summary(LocalDateTime now) {
        long verifiedCustomers = credentialsRepository.countActiveVerifiedByRole(Roles.ROLE_CUSTOMER);
        long unverifiedCustomers = credentialsRepository.countActiveUnverifiedByRole(Roles.ROLE_CUSTOMER);
        long pendingCustomers = credentialsRepository.countActiveUnverifiedWithValidLinkByRole(Roles.ROLE_CUSTOMER, now);

        return new UserSummaryDTO(
                credentialsRepository.countActiveByRole(Roles.ROLE_ADMIN),
                credentialsRepository.countActiveByRole(Roles.ROLE_EMPLOYEE),
                verifiedCustomers,
                pendingCustomers,
                Math.max(0, unverifiedCustomers - pendingCustomers));
    }
}
