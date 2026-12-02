package com.utn.corralon.features.productImage.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.FileStorageException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Validacion y almacenamiento de imagenes subidas (JPG, PNG, WEBP; hasta 5 MB; se comprueba el contenido real, no solo
 * la extension). Lo comparten las imagenes de productos y las portadas de campanas.
 */
@Component
@Slf4j
public class ImageFileSupport {

    public static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024;

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("image/jpeg", "image/jpg", "image/png", "image/webp");
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");

    @Value("${app.upload.dir:uploads}")
    private String uploadDir;

    /** Archivo guardado: ruta absoluta y ruta relativa a la carpeta de subidas (la que se persiste). */
    public record StoredImage(Path path, String relativePath) {
    }

    public Path directory(String folder) {
        return uploadRoot().resolve(folder).normalize();
    }

    public void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Image file is empty.");
        }

        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new BadRequestException("Each image must be smaller than 5 MB.");
        }

        String contentType = file.getContentType();
        if (contentType != null
                && !contentType.isBlank()
                && !"application/octet-stream".equalsIgnoreCase(contentType)
                && !ALLOWED_CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("Only JPG, JPEG, PNG and WEBP images are allowed.");
        }

        String originalName = file.getOriginalFilename();
        if (originalName == null || !hasAllowedExtension(originalName)) {
            throw new BadRequestException("Only JPG, JPEG, PNG and WEBP images are allowed.");
        }
    }

    /** Valida y guarda la imagen en {@code <subidas>/<carpeta>/<uuid>.<ext>}. */
    public StoredImage store(MultipartFile file, String folder) throws IOException {
        validateFile(file);

        Path directory = directory(folder);
        Files.createDirectories(directory);

        String extension = detectImageExtension(file);
        String fileName = createUniqueFileName(directory, extension);
        Path target = directory.resolve(fileName).normalize();

        if (!target.startsWith(directory)) {
            throw new BadRequestException("Invalid image file name.");
        }

        try (InputStream inputStream = file.getInputStream()) {
            Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
        }

        return new StoredImage(target, folder + "/" + fileName);
    }

    public void deleteStored(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return;
        }

        Path root = uploadRoot();
        Path file = root.resolve(relativePath).normalize();

        if (!file.startsWith(root)) {
            log.warn("Skipping deletion of suspicious image path: {}", relativePath);
            return;
        }

        try {
            Files.deleteIfExists(file);
        } catch (IOException ex) {
            log.warn("Could not delete image file {}", file, ex);
        }
    }

    public void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ex) {
            log.warn("Could not delete image file {}", file, ex);
        }
    }

    private Path uploadRoot() {
        return Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    private boolean hasAllowedExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');

        if (dotIndex < 0 || dotIndex == fileName.length() - 1) {
            return false;
        }

        String extension = fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        return ALLOWED_EXTENSIONS.contains(extension);
    }

    private String detectImageExtension(MultipartFile file) {
        try (InputStream inputStream = file.getInputStream()) {
            byte[] header = inputStream.readNBytes(12);

            if (isJpeg(header)) {
                return "jpg";
            }

            if (isPng(header)) {
                return "png";
            }

            if (isWebp(header)) {
                return "webp";
            }
        } catch (IOException ex) {
            throw new FileStorageException("Could not read the image file.", ex);
        }

        throw new BadRequestException("The file content is not a valid JPG, JPEG, PNG or WEBP image.");
    }

    private boolean isJpeg(byte[] header) {
        return header.length >= 3
                && (header[0] & 0xFF) == 0xFF
                && (header[1] & 0xFF) == 0xD8
                && (header[2] & 0xFF) == 0xFF;
    }

    private boolean isPng(byte[] header) {
        return header.length >= 8
                && (header[0] & 0xFF) == 0x89
                && header[1] == 'P'
                && header[2] == 'N'
                && header[3] == 'G'
                && (header[4] & 0xFF) == 0x0D
                && (header[5] & 0xFF) == 0x0A
                && (header[6] & 0xFF) == 0x1A
                && (header[7] & 0xFF) == 0x0A;
    }

    private boolean isWebp(byte[] header) {
        return header.length >= 12
                && header[0] == 'R'
                && header[1] == 'I'
                && header[2] == 'F'
                && header[3] == 'F'
                && header[8] == 'W'
                && header[9] == 'E'
                && header[10] == 'B'
                && header[11] == 'P';
    }

    private String createUniqueFileName(Path directory, String extension) {
        String fileName;

        do {
            fileName = UUID.randomUUID() + "." + extension;
        } while (Files.exists(directory.resolve(fileName)));

        return fileName;
    }
}
