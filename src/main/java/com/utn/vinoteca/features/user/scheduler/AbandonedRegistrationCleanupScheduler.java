package com.utn.vinoteca.features.user.scheduler;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.user.service.AbandonedRegistrationCleanupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Proceso programado que elimina los registros que nunca confirmaron su correo en 7 dias.
 * Corre solo (cada hora por defecto); un administrador no tiene que hacer nada.
 *
 * Se puede apagar con {@code app.email-verification.abandoned-cleanup.enabled=false}
 * (las pruebas lo apagan para no competir con sus datos).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.email-verification.abandoned-cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AbandonedRegistrationCleanupScheduler {

    private final AbandonedRegistrationCleanupService cleanupService;

    @Scheduled(
            fixedDelayString = "${app.email-verification.abandoned-cleanup.interval-ms:3600000}",
            initialDelayString = "${app.email-verification.abandoned-cleanup.initial-delay-ms:300000}"
    )
    public void run() {
        try {
            cleanupService.cleanup(AppTime.now());
        } catch (RuntimeException e) {
            // Un fallo no debe detener las proximas corridas.
            log.error("Fallo la limpieza de registros abandonados", e);
        }
    }
}
