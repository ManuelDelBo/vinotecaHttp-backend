package com.utn.vinoteca.features.imageStorage.migration;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Informe CSV escrito fila por fila (y volcado a disco): sirve aunque la migracion se interrumpa. */
public class MigrationReportWriter implements Consumer<MigrationModels.Result>, AutoCloseable {

    private static final String HEADER =
            "tipo,estado,registro,propietario,principal,ruta_local,public_id,secure_url,bytes,detalle";

    private final Path file;
    private final BufferedWriter writer;

    public MigrationReportWriter(Path directory, MigrationModels.Mode mode, LocalDateTime now) {
        try {
            Files.createDirectories(directory);
            this.file = Files.createTempFile(directory,
                    mode.name().toLowerCase().replace('_', '-') + "-"
                            + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(now) + "-", ".csv");
            this.writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
            line(HEADER);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public Path file() {
        return file;
    }

    @Override
    public void accept(MigrationModels.Result result) {
        line(Stream.of(result.kind(), result.status(), result.externalId(), result.ownerId(), result.principal(),
                        result.imagePath(), result.publicId(), result.secureUrl(),
                        result.bytes() < 0 ? null : result.bytes(), result.detail())
                .map(MigrationReportWriter::csv)
                .collect(Collectors.joining(",")));
    }

    private static String csv(Object value) {
        if (value == null) {
            return "";
        }

        String text = value.toString();
        return text.matches("(?s).*[\",\\r\\n].*") ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }

    private void line(String text) {
        try {
            writer.write(text);
            writer.newLine();
            writer.flush();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Override
    public void close() {
        try {
            writer.close();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
