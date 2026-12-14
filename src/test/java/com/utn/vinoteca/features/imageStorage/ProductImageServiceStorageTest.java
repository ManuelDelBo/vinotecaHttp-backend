package com.utn.vinoteca.features.imageStorage;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.ImageStorageUnavailableException;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.product.repository.ProductRepository;
import com.utn.vinoteca.features.productImage.entity.ProductImageEntity;
import com.utn.vinoteca.features.productImage.mapper.ProductImageMapper;
import com.utn.vinoteca.features.productImage.repository.ProductImageRepository;
import com.utn.vinoteca.features.productImage.service.ImageFileSupport;
import com.utn.vinoteca.features.productImage.service.ProductImageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Subida de imagenes de productos contra un almacenamiento FALSO (sin Cloudinary ni disco ni base). */
class ProductImageServiceStorageTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    private final UUID productId = UUID.randomUUID();
    private ProductRepository productRepository;
    private ProductImageRepository imageRepository;
    private FakeImageStorage cloud;
    private InMemoryDeletionOutbox outbox;
    private ProductImageService service;

    @BeforeEach
    void setUp() {
        productRepository = mock(ProductRepository.class);
        imageRepository = mock(ProductImageRepository.class);
        cloud = new FakeImageStorage();
        outbox = new InMemoryDeletionOutbox();

        ImageStorageGateway gateway = new ImageStorageGateway(cloud, outbox);
        service = new ProductImageService(productRepository, imageRepository, mock(ProductImageMapper.class), new ImageFileSupport(),
                gateway, mock(PlatformTransactionManager.class));

        when(productRepository.existsByExternalId(productId)).thenReturn(true);
        when(productRepository.findByExternalIdForUpdate(productId)).thenReturn(Optional.of(mock(ProductEntity.class)));
        when(imageRepository.countByProductExternalId(productId)).thenReturn(0L);
        when(imageRepository.findFirstByProductExternalIdAndPrincipalTrue(productId)).thenReturn(Optional.empty());
    }

    private static MockMultipartFile png(String name) {
        return new MockMultipartFile("files", name, "image/png", PNG);
    }

    @Test
    void successfulUploadStoresEveryFileAndMarksOnlyTheFirstAsPrincipal() {
        when(imageRepository.saveAllAndFlush(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        service.upload(productId, List.of(png("a.png"), png("b.png")));

        assertThat(cloud.live).hasSize(2);
        assertThat(cloud.deleteCalls).isEmpty();
        verify(imageRepository).saveAllAndFlush(org.mockito.ArgumentMatchers.argThat(list -> {
            @SuppressWarnings("unchecked")
            List<ProductImageEntity> images = (List<ProductImageEntity>) list;
            return images.size() == 2 && images.get(0).isPrincipal() && !images.get(1).isPrincipal()
                    && images.get(0).getImagePath().startsWith("vinoteca-dev/products/")
                    && images.get(0).getPublicId().equals(images.get(0).getImagePath())
                    && images.get(0).getSecureUrl().startsWith("https://");
        }));
    }

    @Test
    void anInvalidFileUploadsNothing() {
        MockMultipartFile fake = new MockMultipartFile("files", "x.png", "image/png", new byte[]{1, 2, 3, 4});

        assertThatThrownBy(() -> service.upload(productId, List.of(png("a.png"), fake)))
                .isInstanceOf(BadRequestException.class);

        assertThat(cloud.storeCalls).isZero();
        verify(imageRepository, never()).saveAllAndFlush(anyList());
    }

    @Test
    void aCloudinaryFailureOnTheSecondFileUndoesTheFirst() {
        cloud.failStoreOnCall = 2;

        assertThatThrownBy(() -> service.upload(productId, List.of(png("a.png"), png("b.png"), png("c.png"))))
                .isInstanceOf(ImageStorageUnavailableException.class);

        assertThat(cloud.live).isEmpty();
        verify(imageRepository, never()).saveAllAndFlush(anyList());
    }

    @Test
    void aDatabaseFailureUndoesEveryUpload() {
        when(imageRepository.saveAllAndFlush(anyList())).thenThrow(new IllegalStateException("db caida"));

        assertThatThrownBy(() -> service.upload(productId, List.of(png("a.png"), png("b.png"))))
                .isInstanceOf(IllegalStateException.class);

        assertThat(cloud.live).isEmpty();
    }

    @Test
    void ifTheUndoAlsoFails_everyResourceStaysRecorded() {
        when(imageRepository.saveAllAndFlush(anyList())).thenThrow(new IllegalStateException("db caida"));
        cloud.failAllDeletes = true;

        assertThatThrownBy(() -> service.upload(productId, List.of(png("a.png"), png("b.png"))))
                .isInstanceOf(IllegalStateException.class);

        assertThat(outbox.open()).containsExactlyInAnyOrderElementsOf(cloud.live.keySet()).hasSize(2);
    }

    @Test
    void theLimitOfFiveImagesIsStillEnforcedBeforeUploading() {
        when(imageRepository.countByProductExternalId(productId)).thenReturn(5L);

        assertThatThrownBy(() -> service.upload(productId, List.of(png("a.png"))))
                .isInstanceOf(BadRequestException.class);

        assertThat(cloud.storeCalls).isZero();
    }
}
