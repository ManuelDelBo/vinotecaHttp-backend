package com.utn.vinoteca.features.imageStorage;

import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.campaign.service.CampaignMapper;
import com.utn.vinoteca.features.imageStorage.pending.PendingRetryProperties;
import com.utn.vinoteca.features.productImage.entity.ProductImageEntity;
import com.utn.vinoteca.features.productImage.mapper.ProductImageMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** La URL publicada es siempre la de Cloudinary; nunca una ruta de archivo. */
class ImagePublicUrlTest {

    private final ProductImageMapper mapper = new ProductImageMapper();

    @Test
    void aProductImagePublishesTheSecureUrl() {
        var response = mapper.toResponse(ProductImageEntity.builder()
                .imagePath("products/a.jpg")
                .publicId("vinoteca-dev/products/a")
                .secureUrl("https://res.cloudinary.com/demo/a.jpg")
                .build());

        assertThat(response.getUrl()).isEqualTo("https://res.cloudinary.com/demo/a.jpg");
        assertThat(response.getImagePath()).isEqualTo("products/a.jpg");
    }

    @Test
    void aStoredPathIsNeverPublishedAsAUrl() {
        assertThat(mapper.toResponse(ProductImageEntity.builder().imagePath("products/a.jpg").build()).getUrl()).isNull();
        assertThat(CampaignMapper.coverUrl(CampaignEntity.builder().coverImagePath("campaigns/x.png").build())).isNull();
    }

    @Test
    void campaignCoversPublishTheSecureUrl() {
        assertThat(CampaignMapper.coverUrl(CampaignEntity.builder().build())).isNull();
        assertThat(CampaignMapper.coverUrl(CampaignEntity.builder().coverImagePath("campaigns/x.png")
                .coverSecureUrl("https://res.cloudinary.com/demo/x").build()))
                .isEqualTo("https://res.cloudinary.com/demo/x");
    }

    @Test
    void theRetryDelayDoublesAndHasAFloorAndACeiling() {
        PendingRetryProperties properties = new PendingRetryProperties(null, null, 1, null);

        assertThat(properties.delayAfter(1)).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.delayAfter(3)).isEqualTo(Duration.ofMinutes(20));
        assertThat(properties.delayAfter(50)).isEqualTo(Duration.ofHours(24));
    }
}
