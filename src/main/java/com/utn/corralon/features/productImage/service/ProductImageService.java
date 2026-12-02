package com.utn.corralon.features.productImage.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.FileStorageException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.product.entity.ProductEntity;
import com.utn.corralon.features.product.repository.ProductRepository;
import com.utn.corralon.features.productImage.dto.ProductImageResponseDTO;
import com.utn.corralon.features.productImage.entity.ProductImageEntity;
import com.utn.corralon.features.productImage.mapper.ProductImageMapper;
import com.utn.corralon.features.productImage.repository.ProductImageRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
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

    @Override
    @Transactional
    public List<ProductImageResponseDTO> upload(UUID productExternalId, List<MultipartFile> files) {
        ProductEntity product = productRepository.findByExternalId(productExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found. ID: ", productExternalId));

        if (files == null || files.isEmpty()) {
            throw new BadRequestException("At least one image file is required.");
        }

        long currentCount = productImageRepository.countByProductExternalId(productExternalId);
        if (currentCount + files.size() > MAX_IMAGES_PER_PRODUCT) {
            throw new BadRequestException("A product can have at most " + MAX_IMAGES_PER_PRODUCT + " images.");
        }

        List<Path> storedFiles = new ArrayList<>();
        List<ProductImageEntity> newImages = new ArrayList<>();
        boolean hasPrincipal = productImageRepository
                .findFirstByProductExternalIdAndPrincipalTrue(productExternalId)
                .isPresent();

        try {
            for (MultipartFile file : files) {
                ImageFileSupport.StoredImage stored = imageFiles.store(file, PRODUCTS_FOLDER);
                storedFiles.add(stored.path());

                newImages.add(ProductImageEntity.builder()
                        .imagePath(stored.relativePath())
                        .principal(!hasPrincipal && newImages.isEmpty())
                        .product(product)
                        .build());
            }

            List<ProductImageEntity> savedImages = productImageRepository.saveAll(newImages);

            return savedImages.stream()
                    .map(productImageMapper::toResponse)
                    .toList();
        } catch (BadRequestException | BusinessRuleException ex) {
            storedFiles.forEach(imageFiles::deleteQuietly);
            throw ex;
        } catch (IOException ex) {
            storedFiles.forEach(imageFiles::deleteQuietly);
            throw new FileStorageException("Could not store the image files.", ex);
        } catch (RuntimeException ex) {
            storedFiles.forEach(imageFiles::deleteQuietly);
            throw ex;
        }
    }

    @Override
    @Transactional
    public void delete(UUID productExternalId, UUID imageExternalId) {
        ensureProductExists(productExternalId);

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

        imageFiles.deleteStored(image.getImagePath());
    }

    @Override
    @Transactional
    public ProductImageResponseDTO setPrincipal(UUID productExternalId, UUID imageExternalId) {
        ensureProductExists(productExternalId);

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
