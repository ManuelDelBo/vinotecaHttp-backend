package com.utn.vinoteca.features.productImage.service;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.FileStorageException;
import com.utn.vinoteca.features.imageStorage.model.ValidatedImage;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Validacion de imagenes subidas (JPG, PNG, WEBP; hasta 5 MB; se comprueba el contenido real, no solo la extension).
 * Lo comparten las imagenes de productos y las portadas de campanas. No guarda nada: donde se almacena lo decide
 * {@code ImageStorageGateway} (Cloudinary).
 */
@Component
public class ImageFileSupport {

    public static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024;

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("image/jpeg", "image/jpg", "image/png", "image/webp");
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");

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

    /** Valida todo (tamano, tipo declarado, extension y firma real) y devuelve el contenido listo para guardar. */
    public ValidatedImage validate(MultipartFile file) {
        validateFile(file);

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw new FileStorageException("Could not read the image file.", ex);
        }

        return validateContent(content);
    }

    /** Valida un contenido ya leido (tamano y firma real): subidas y archivos existentes que se migran. */
    public ValidatedImage validateContent(byte[] content) {
        if (content.length == 0) {
            throw new BadRequestException("Image file is empty.");
        }

        if (content.length > MAX_FILE_SIZE_BYTES) {
            throw new BadRequestException("Each image must be smaller than 5 MB.");
        }

        return new ValidatedImage(content, detectImageExtension(content));
    }

    private boolean hasAllowedExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');

        if (dotIndex < 0 || dotIndex == fileName.length() - 1) {
            return false;
        }

        String extension = fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        return ALLOWED_EXTENSIONS.contains(extension);
    }

    private String detectImageExtension(byte[] content) {
        byte[] header = java.util.Arrays.copyOf(content, Math.min(content.length, 12));

        if (isJpeg(header)) {
            return "jpg";
        }

        if (isPng(header)) {
            return "png";
        }

        if (isWebp(header)) {
            return "webp";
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
}
