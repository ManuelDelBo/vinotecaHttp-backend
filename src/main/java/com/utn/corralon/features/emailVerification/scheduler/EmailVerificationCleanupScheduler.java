package com.utn.corralon.features.emailVerification.scheduler;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.emailVerification.repository.EmailVerificationTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** Borra los tokens de verificacion vencidos o usados hace mas de 7 dias. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.email-verification.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class EmailVerificationCleanupScheduler {

    private final EmailVerificationTokenRepository tokens;

    @Scheduled(
            fixedDelayString = "${app.email-verification.cleanup.interval-ms:21600000}",
            initialDelayString = "${app.email-verification.cleanup.initial-delay-ms:600000}"
    )
    @Transactional
    public void purgeOldTokens() {
        int removed = tokens.purgeBefore(AppTime.now().minusDays(7));

        if (removed > 0) {
            log.info("Tokens de verificacion antiguos eliminados: {}", removed);
        }
    }
}
