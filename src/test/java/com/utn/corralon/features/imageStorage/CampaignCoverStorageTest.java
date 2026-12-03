package com.utn.corralon.features.imageStorage;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.ImageStorageUnavailableException;
import com.utn.corralon.features.campaign.entity.CampaignEntity;
import com.utn.corralon.features.campaign.repository.CampaignRepository;
import com.utn.corralon.features.campaign.service.CampaignMapper;
import com.utn.corralon.features.campaign.service.CampaignPublishMailer;
import com.utn.corralon.features.campaign.service.CampaignService;
import com.utn.corralon.features.promotion.repository.PromotionRepository;
import com.utn.corralon.features.imageStorage.model.StoredImage;
import com.utn.corralon.features.productImage.service.ImageFileSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Portadas de campanas: reemplazo y baja contra un Cloudinary FALSO. */
class CampaignCoverStorageTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    private final UUID campaignId = UUID.randomUUID();
    private CampaignRepository campaignRepository;
    private FakeImageStorage cloud;
    private InMemoryDeletionOutbox outbox;
    private CampaignEntity campaign;
    private CampaignService service;

    private static final String OLD = "vinoteca-dev/campaigns/portada-vieja";

    @BeforeEach
    void setUp() {
        campaignRepository = mock(CampaignRepository.class);
        cloud = new FakeImageStorage();
        outbox = new InMemoryDeletionOutbox();

        ImageStorageGateway gateway = new ImageStorageGateway(cloud, outbox);
        service = new CampaignService(campaignRepository, mock(PromotionRepository.class), mock(CampaignMapper.class),
                new ImageFileSupport(), gateway, mock(CampaignPublishMailer.class), mock(PlatformTransactionManager.class),
                Clock.systemUTC());

        String url = "https://res.cloudinary.com/demo/image/upload/" + OLD;
        campaign = CampaignEntity.builder().coverImagePath(OLD).coverPublicId(OLD).coverSecureUrl(url).build();
        cloud.live.put(OLD, new StoredImage(OLD, OLD, url));

        when(campaignRepository.existsByExternalId(campaignId)).thenReturn(true);
        when(campaignRepository.findByExternalIdForUpdate(campaignId)).thenReturn(Optional.of(campaign));
        when(campaignRepository.saveAndFlush(any(CampaignEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static MockMultipartFile png() {
        return new MockMultipartFile("file", "portada.png", "image/png", PNG);
    }

    @Test
    void replacingTheCoverStoresTheNewOneAndDeletesTheOldOne() {
        service.uploadCover(campaignId, png());

        assertThat(campaign.getCoverPublicId()).startsWith("vinoteca-dev/campaigns/").isNotEqualTo(OLD);
        assertThat(cloud.live).hasSize(1).doesNotContainKey(OLD);
    }

    @Test
    void ifCloudinaryFailsTheOldCoverIsKeptUntouched() {
        cloud.failStoreOnCall = 1;

        assertThatThrownBy(() -> service.uploadCover(campaignId, png())).isInstanceOf(ImageStorageUnavailableException.class);

        assertThat(campaign.getCoverPublicId()).isEqualTo(OLD);
        assertThat(cloud.live).containsKey(OLD);
        assertThat(cloud.deleteCalls).isEmpty();
    }

    @Test
    void ifTheDatabaseFailsTheNewUploadIsUndoneAndTheOldCoverIsKept() {
        when(campaignRepository.saveAndFlush(any(CampaignEntity.class))).thenThrow(new IllegalStateException("db caida"));

        assertThatThrownBy(() -> service.uploadCover(campaignId, png())).isInstanceOf(IllegalStateException.class);

        assertThat(cloud.live).containsOnlyKeys(OLD);
    }

    @Test
    void anInvalidImageTouchesNothing() {
        MockMultipartFile invalid = new MockMultipartFile("file", "x.png", "image/png", new byte[]{1, 2, 3, 4});

        assertThatThrownBy(() -> service.uploadCover(campaignId, invalid)).isInstanceOf(BadRequestException.class);

        assertThat(cloud.storeCalls).isZero();
        verify(campaignRepository, never()).saveAndFlush(any());
        assertThat(cloud.live).containsKey(OLD);
    }

    @Test
    void removingTheCoverDeletesTheResourceOnlyAfterSaving() {
        service.removeCover(campaignId);

        assertThat(campaign.getCoverImagePath()).isNull();
        assertThat(cloud.live).isEmpty();
    }

    @Test
    void aNewCoverStoresPublicIdAndSecureUrl() {
        service.uploadCover(campaignId, png());

        assertThat(campaign.getCoverPublicId()).startsWith("vinoteca-dev/campaigns/").isEqualTo(campaign.getCoverImagePath());
        assertThat(campaign.getCoverSecureUrl()).startsWith("https://");
    }

    @Test
    void ifDeletingTheOldCoverFailsItStaysRecordedAndTheResponseIsUnaffected() {
        cloud.failAllDeletes = true;

        service.removeCover(campaignId);

        assertThat(campaign.getCoverImagePath()).isNull();
        assertThat(campaign.getCoverPublicId()).isNull();
        assertThat(campaign.getCoverSecureUrl()).isNull();
        assertThat(outbox.open()).containsExactly(OLD);
    }
}
