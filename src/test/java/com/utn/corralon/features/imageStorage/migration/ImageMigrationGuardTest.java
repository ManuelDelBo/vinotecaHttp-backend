package com.utn.corralon.features.imageStorage.migration;

import org.junit.jupiter.api.Test;

import static com.utn.corralon.features.imageStorage.migration.ImageMigrationApplication.refusal;
import static com.utn.corralon.features.imageStorage.migration.MigrationModels.Mode;
import static org.assertj.core.api.Assertions.assertThat;

/** Controles previos de la herramienta: que pedidos se rechazan antes de tocar nada. */
class ImageMigrationGuardTest {

    @Test
    void dryRunAndVerifyNeedNoConfirmationNorCredentials() {
        assertThat(refusal(Mode.DRY_RUN, null, 0, false, false)).isNull();
        assertThat(refusal(Mode.VERIFY, null, 0, false, false)).isNull();
    }

    @Test
    void executeRequiresTheExactConfirmation() {
        for (String confirm : new String[]{null, "", "migrar", "SI", "MIGRAR "}) {
            assertThat(refusal(Mode.EXECUTE, confirm, 1, false, true)).contains("confirm=MIGRAR");
        }
    }

    @Test
    void forgettingTheLimitNeverMigratesEverything() {
        assertThat(refusal(Mode.EXECUTE, "MIGRAR", 0, false, true)).contains("cuantas imagenes");
        assertThat(refusal(Mode.EXECUTE, "MIGRAR", 1, true, true)).contains("cuantas imagenes");
        assertThat(refusal(Mode.EXECUTE, "MIGRAR", -1, false, true)).contains("negativo");
    }

    @Test
    void executeRequiresCredentials() {
        assertThat(refusal(Mode.EXECUTE, "MIGRAR", 1, false, false)).contains("CLOUDINARY_");
    }

    @Test
    void aConfirmedLimitedOrCompleteRunIsAccepted() {
        assertThat(refusal(Mode.EXECUTE, "MIGRAR", 1, false, true)).isNull();
        assertThat(refusal(Mode.EXECUTE, "MIGRAR", 0, true, true)).isNull();
    }
}
