package com.utn.corralon.features.imageStorage.migration;

import com.utn.corralon.features.productImage.entity.ProductImageEntity;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Lecturas y actualizaciones de la migracion. Las actualizaciones son condicionales (la fila sigue como se leyo) y solo
 * tocan los dos campos de Cloudinary: no cambian image_path, la imagen principal ni updated_at.
 */
public interface ImageMigrationRepository extends Repository<ProductImageEntity, Long> {

    @Query("""
            SELECT new com.utn.corralon.features.imageStorage.migration.MigrationModels$Row(
                   i.id, i.externalId, i.product.externalId, i.principal, i.imagePath, i.publicId, i.secureUrl)
              FROM ProductImageEntity i ORDER BY i.id
            """)
    List<MigrationModels.Row> productImages();

    @Query("""
            SELECT new com.utn.corralon.features.imageStorage.migration.MigrationModels$Row(
                   c.id, c.externalId, c.externalId, false, c.coverImagePath, c.coverPublicId, c.coverSecureUrl)
              FROM CampaignEntity c
             WHERE c.coverImagePath IS NOT NULL OR c.coverPublicId IS NOT NULL
             ORDER BY c.id
            """)
    List<MigrationModels.Row> campaignCovers();

    @Modifying
    @Transactional
    @Query("""
            UPDATE ProductImageEntity i SET i.publicId = :publicId, i.secureUrl = :secureUrl
             WHERE i.id = :id AND i.publicId IS NULL AND i.imagePath = :imagePath
            """)
    int linkProductImage(@Param("id") Long id, @Param("imagePath") String imagePath, @Param("publicId") String publicId,
                         @Param("secureUrl") String secureUrl);

    @Modifying
    @Transactional
    @Query("""
            UPDATE CampaignEntity c SET c.coverPublicId = :publicId, c.coverSecureUrl = :secureUrl
             WHERE c.id = :id AND c.coverPublicId IS NULL AND c.coverImagePath = :imagePath
            """)
    int linkCampaignCover(@Param("id") Long id, @Param("imagePath") String imagePath, @Param("publicId") String publicId,
                          @Param("secureUrl") String secureUrl);

    @Query("SELECT COUNT(i) FROM ProductImageEntity i WHERE i.publicId = :publicId")
    long productImagesUsing(@Param("publicId") String publicId);

    @Query("SELECT COUNT(c) FROM CampaignEntity c WHERE c.coverPublicId = :publicId")
    long campaignsUsing(@Param("publicId") String publicId);
}
