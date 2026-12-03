package com.utn.corralon.features.imageStorage.migration;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.imageStorage.ImageStorageGateway;
import com.utn.corralon.features.imageStorage.config.CloudinaryProperties;
import com.utn.corralon.features.imageStorage.config.ImageStorageConfig;
import com.utn.corralon.features.imageStorage.pending.CloudinaryPendingDeletionRepository;
import com.utn.corralon.features.imageStorage.pending.DeletionOutbox;
import com.utn.corralon.features.imageStorage.pending.JpaDeletionOutbox;
import com.utn.corralon.features.imageStorage.storage.IdentifiedImageStorage;
import com.utn.corralon.features.productImage.service.ImageFileSupport;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Locale;

import static com.utn.corralon.features.imageStorage.migration.MigrationModels.*;

/**
 * Programa APARTE para migrar archivos de imagen a Cloudinary (scripts/migrate-images.ps1); se conserva para verificar las
 * URL guardadas y para recuperar desde una copia de la antigua carpeta uploads/ (app.upload.dir).
 * Levanta solo la base y el almacenamiento: sin
 * servidor web, sin tareas programadas y sin el alta de roles y permisos del arranque normal, asi que el modo DRY_RUN
 * no escribe nada en la base. No tiene anotaciones de componente: la aplicacion normal no lo detecta.
 *
 * Propiedades: app.image-migration.mode = dry-run (defecto) | execute | verify; app.image-migration.confirm = MIGRAR
 * (obligatorio en execute); en execute, ademas, exactamente una de app.image-migration.limit (1 o mas imagenes) o
 * app.image-migration.all=true: olvidar el limite nunca migra todo. app.image-migration.report-dir.
 *
 * Codigo de salida: 0 sin problemas, 1 con imagenes con problemas, 2 configuracion incorrecta.
 */
@EnableAutoConfiguration
@EntityScan(basePackages = "com.utn.corralon")
@EnableJpaRepositories(basePackageClasses = {ImageMigrationRepository.class, CloudinaryPendingDeletionRepository.class})
@Import({ImageStorageConfig.class, AppTime.class, ImageFileSupport.class,
        JpaDeletionOutbox.class, ImageStorageGateway.class})
public class ImageMigrationApplication {

    public static final String CONFIRMATION = "MIGRAR";

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(ImageMigrationApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        // Los argumentos ganan a cualquier .env: la herramienta nunca altera el esquema ni arranca contenedores.
        String[] arguments = Arrays.copyOf(args, args.length + 2);
        arguments[args.length] = "--spring.jpa.hibernate.ddl-auto=validate";
        arguments[args.length + 1] = "--spring.docker.compose.enabled=false";

        ConfigurableApplicationContext context = application.run(arguments);
        int code = migrate(context);

        System.exit(SpringApplication.exit(context, () -> code));
    }

    /** Motivo por el que no se puede ejecutar ese pedido, o nulo si se puede. */
    static String refusal(Mode mode, String confirm, int limit, boolean all, boolean hasCredentials) {
        if (limit < 0) {
            return "El limite no puede ser negativo.";
        }
        if (mode != Mode.EXECUTE) {
            return null;
        }
        if (!CONFIRMATION.equals(confirm)) {
            return "La migracion real requiere --app.image-migration.confirm=" + CONFIRMATION + ".";
        }
        if (all == (limit > 0)) {
            return "La migracion real requiere indicar cuantas imagenes: un limite de 1 o mas, o todas (no ambos).";
        }
        if (!hasCredentials) {
            return "Faltan CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY o CLOUDINARY_API_SECRET.";
        }
        return null;
    }

    static int migrate(ConfigurableApplicationContext context) {
        Environment env = context.getEnvironment();
        String requested = env.getProperty("app.image-migration.mode", "dry-run");

        Mode mode;
        try {
            mode = Mode.valueOf(requested.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException ex) {
            System.out.println("Modo no valido: '" + requested + "'. Valores: dry-run, execute, verify.");
            return 2;
        }

        CloudinaryProperties cloudinary = context.getBean(CloudinaryProperties.class);
        IdentifiedImageStorage target = context.getBeanProvider(IdentifiedImageStorage.class).getIfAvailable();

        int limit = env.getProperty("app.image-migration.limit", Integer.class, 0);
        boolean all = env.getProperty("app.image-migration.all", Boolean.class, false);

        String refusal = refusal(mode, env.getProperty("app.image-migration.confirm"), limit, all, target != null);
        if (refusal != null) {
            System.out.println(refusal + " No se hizo ningun cambio.");
            return 2;
        }

        Path uploadRoot = Path.of(env.getProperty("app.upload.dir", "uploads")).toAbsolutePath().normalize();
        Path reportDir = Path.of(env.getProperty("app.image-migration.report-dir", "migration-reports"));

        ImageMigrationService service = new ImageMigrationService(
                context.getBean(ImageMigrationRepository.class),
                context.getBean(ImageFileSupport.class),
                uploadRoot,
                cloudinary.folder(),
                target,
                new HttpImageUrlVerifier(),
                context.getBean(ImageStorageGateway.class),
                context.getBean(DeletionOutbox.class),
                context.getBean(PlatformTransactionManager.class));

        System.out.println("Modo: " + mode + " | base: " + env.getProperty("spring.datasource.url")
                + " | uploads: " + uploadRoot + " | carpeta Cloudinary: " + cloudinary.folder()
                + (mode == Mode.EXECUTE ? " | imagenes a subir: " + (all ? "TODAS" : "hasta " + limit) : ""));

        try (MigrationReportWriter writer = new MigrationReportWriter(reportDir, mode, LocalDateTime.now())) {
            Report report = service.run(mode, limit, writer);

            for (Status status : Status.values()) {
                if (report.count(status) > 0) {
                    System.out.println("  " + status + ": " + report.count(status));
                }
            }
            if (report.abortedReason() != null) {
                System.out.println("  INTERRUMPIDA: " + report.abortedReason());
            }
            System.out.println("Informe: " + writer.file().toAbsolutePath());

            return report.hasProblems() ? 1 : 0;
        }
    }
}
