package com.utn.vinoteca.features.imageStorage.config;

import com.utn.vinoteca.features.imageStorage.storage.IdentifiedImageStorage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.SpringFactoriesLoader;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Cloudinary es obligatorio: sin credenciales la aplicacion no arranca y lo dice claramente, sin mostrar valores. */
class ImageStorageConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ImageStorageConfig.class);

    @Test
    void withoutCredentialsTheContextFailsNamingTheMissingVariables() {
        runner.run(context -> assertThat(context.getStartupFailure())
                .rootCause()
                .isInstanceOf(MissingCloudinaryCredentialsException.class)
                .hasMessageContaining("CLOUDINARY_CLOUD_NAME")
                .hasMessageContaining("CLOUDINARY_API_KEY")
                .hasMessageContaining("CLOUDINARY_API_SECRET"));
    }

    @Test
    void onlyTheMissingVariablesAreNamed_andNoValueIsShown() {
        runner.withPropertyValues("app.cloudinary.cloud-name=nube", "app.cloudinary.api-key=clave-visible",
                        "app.cloudinary.api-secret=   ")
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause()
                        .hasMessageContaining("(CLOUDINARY_API_SECRET)")
                        .hasMessageNotContaining("clave-visible"));
    }

    @Test
    void withCredentialsCloudinaryIsTheOnlyStorage() {
        runner.withPropertyValues("app.cloudinary.cloud-name=nube", "app.cloudinary.api-key=clave",
                        "app.cloudinary.api-secret=secreto")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(IdentifiedImageStorage.class));
    }

    @Test
    void theStartupFailureIsExplainedByARegisteredAnalyzer() {
        assertThat(SpringFactoriesLoader.forDefaultResourceLocation()
                .load(org.springframework.boot.diagnostics.FailureAnalyzer.class,
                        // Otros analizadores de Spring piden argumentos que aqui no hacen falta: se ignoran.
                        SpringFactoriesLoader.FailureHandler.handleMessage((message, failure) -> { })))
                .anyMatch(MissingCloudinaryCredentialsFailureAnalyzer.class::isInstance);

        MissingCloudinaryCredentialsException cause =
                new MissingCloudinaryCredentialsException(List.of("CLOUDINARY_API_KEY"));
        FailureAnalysis analysis = new MissingCloudinaryCredentialsFailureAnalyzer().analyze(cause);

        assertThat(analysis.getDescription()).contains("CLOUDINARY_API_KEY");
        assertThat(analysis.getAction()).contains(".env");
    }
}
