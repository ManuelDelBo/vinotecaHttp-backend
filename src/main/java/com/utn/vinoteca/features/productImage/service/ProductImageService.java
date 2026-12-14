package com.utn.vinoteca.features.productImage.service;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.imageStorage.ImageOperation;
import com.utn.vinoteca.features.imageStorage.ImageStorageGateway;
import com.utn.vinoteca.features.imageStorage.model.ImageRef;
import com.utn.vinoteca.features.imageStorage.model.StoredImage;
import com.utn.vinoteca.features.imageStorage.model.ValidatedImage;
import com.utn.vinoteca.features.product.repository.ProductRepository;
import com.utn.vinoteca.features.productImage.dto.ProductImageResponseDTO;
import com.utn.vinoteca.features.productImage.entity.ProductImageEntity;
import com.utn.vinoteca.features.productImage.mapper.ProductImageMapper;
import com.utn.vinoteca.features.productImage.repository.ProductImageRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductImageService implements IProductImageService {

    public static final int MAX_IMAGES_PER_PRODUCT = 5;
    private static final String PRODUCTS_FOLDER = "products";

    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final ProductImageMapper productImageMapper;
    private final ImageFileSupport imageFiles;
    private final ImageStorageGateway imageStorage;
    private final PlatformTransactionManager transactionManager;

    @Override
    @Transactional
    public List<ProductImageResponseDTO> getByProduct(UUID productExternalId) {
        ensureProductExists(productExternalId);

        return productImageRepository
                .findByProductExternalIdOrderByPrincipalDescIdAsc(productExternalId)
                .stream()
                .map(productImageMapper::toResponse)
                .toList();
    }

    /** Sin transaccion alrededor: las subidas se hacen sin transaccion ni bloqueos; solo el guardado es transaccional. */
    @Override
    public List<ProductImageResponseDTO> upload(UUID productExternalId, List<MultipartFile> files) {
        // Comprobaciones previas sin cargar entidades: se repiten con el producto bloqueado.
        ensureProductExists(productExternalId);

        if (files == null || files.isEmpty()) {
            throw new BadRequestException("At least one image file is required.");
        }

        ensureRoomFor(productExternalId, files.size());

        // Se valida TODO antes de subir nada: un archivo invalido no deja ninguna subida a medias.
        List<ValidatedImage> validated = files.stream().map(imageFiles::validate).toList();

        ImageOperation operation = imageStorage.begin();

        try {
            List<StoredImage> stored = validated.stream()
                    .map(image -> operation.store(image, PRODUCTS_FOLDER))
                    .toList();

            return new TransactionTemplate(transactionManager)
                    .execute(status -> saveImages(productExternalId, stored, operation));
        } catch (RuntimeException ex) {
            // Si falla una subida, la base o el commit: se deshacen TODAS las subidas de esta operacion.
            operation.abort();
            throw ex;
        }
    }

    private List<ProductImageResponseDTO> saveImages(UUID productExternalId, List<StoredImage> stored,
                                                     ImageOperation operation) {
        ProductEntity product = lockProduct(productExternalId);
        ensureRoomFor(productExternalId, stored.size());

        boolean hasPrincipal = productImageRepository
                .findFirstByProductExternalIdAndPrincipalTrue(productExternalId)
                .isPresent();

        List<ProductImageEntity> newImages = new ArrayList<>();

        for (StoredImage image : stored) {
            newImages.add(ProductImageEntity.builder()
                    .imagePath(image.imagePath())
                    .publicId(image.publicId())
                    .secureUrl(image.secureUrl())
                    .principal(!hasPrincipal && newImages.isEmpty())
                    .product(product)
                    .build());
        }

        List<ProductImageEntity> savedImages = productImageRepository.saveAllAndFlush(newImages);
        operation.confirmUploads();

        return savedImages.stream()
                .map(productImageMapper::toResponse)
                .toList();
    }

    @Override
    public void delete(UUID productExternalId, UUID imageExternalId) {
        ImageOperation operation = imageStorage.begin();

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> remove(productExternalId, imageExternalId, operation));

        // El borrado ya quedo registrado junto con el cambio; recien confirmado se intenta eliminar el recurso.
        operation.afterCommit();
    }

    private void remove(UUID productExternalId, UUID imageExternalId, ImageOperation operation) {
        lockProduct(productExternalId);

        ProductImageEntity image = productImageRepository
                .findByExternalIdAndProductExternalId(imageExternalId, productExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Product image not found. ID: ", imageExternalId));

        long imageCount = productImageRepository.countByProductExternalId(productExternalId);
        if (imageCount <= 1) {
            throw new BusinessRuleException("A product must have at least one image.");
        }

        boolean wasPrincipal = image.isPrincipal();
        productImageRepository.delete(image);

        if (wasPrincipal) {
            productImageRepository.findFirstByProductExternalIdOrderByIdAsc(productExternalId)
                    .filter(candidate -> !candidate.getExternalId().equals(imageExternalId))
                    .ifPresent(candidate -> {
                        candidate.setPrincipal(true);
                        productImageRepository.save(candidate);
                    });
        }

        operation.deleteOnCommit(ImageRef.ofNullable(image.getPublicId()));
    }

    private ProductEntity lockProduct(UUID productExternalId) {
        return productRepository.findByExternalIdForUpdate(productExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found. ID: ", productExternalId));
    }

    private void ensureRoomFor(UUID productExternalId, int newImages) {
        if (productImageRepository.countByProductExternalId(productExternalId) + newImages > MAX_IMAGES_PER_PRODUCT) {
            throw new BadRequestException("A product can have at most " + MAX_IMAGES_PER_PRODUCT + " images.");
        }
    }

    @Override
    @Transactional
    public ProductImageResponseDTO setPrincipal(UUID productExternalId, UUID imageExternalId) {
        // Con el mismo bloqueo que altas y bajas: nunca quedan dos principales ni ninguna.
        lockProduct(productExternalId);

        ProductImageEntity selected = productImageRepository
                .findByExternalIdAndProductExternalId(imageExternalId, productExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Product image not found. ID: ", imageExternalId));

        if (!selected.isPrincipal()) {
            productImageRepository
                    .findByProductExternalIdOrderByPrincipalDescIdAsc(productExternalId)
                    .forEach(image -> {
                        if (image.isPrincipal()) {
                            image.setPrincipal(false);
                            productImageRepository.save(image);
                        }
                    });

            selected.setPrincipal(true);
            productImageRepository.save(selected);
        }

        return productImageMapper.toResponse(selected);
    }

    private void ensureProductExists(UUID productExternalId) {
        if (!productRepository.existsByExternalId(productExternalId)) {
            throw new ResourceNotFoundException("Product not found. ID: ", productExternalId);
        }
    }
}
