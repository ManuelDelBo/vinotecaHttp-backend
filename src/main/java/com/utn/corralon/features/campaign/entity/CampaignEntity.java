package com.utn.corralon.features.campaign.entity;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.promotion.entity.PromotionEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Campana: agrupa promociones bajo una pagina publica propia. Las fechas son hora de Argentina (la que calcula la
 * aplicacion con su Clock) y se guardan tal cual.
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "campaigns")
// Solo se actualizan las columnas cambiadas: una copia leida antes de un reemplazo no restaura referencias viejas.
@DynamicUpdate
public class CampaignEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "external_id", nullable = false, unique = true, updatable = false)
    @UuidGenerator
    private UUID externalId;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", length = 2000)
    private String description;

    @Column(name = "slug", nullable = false, unique = true, length = 120)
    private String slug;

    /**
     * Igual a {@link #coverPublicId}. Las portadas migradas conservan la ruta del archivo original.
     */
    @Column(name = "cover_image_path", length = 255)
    private String coverImagePath;

    /** Identificador del recurso en Cloudinary; nulo si no tiene portada. */
    @Column(name = "cover_public_id", unique = true, length = 255)
    private String coverPublicId;

    /** URL https en Cloudinary; si existe, es la que se publica. */
    @Column(name = "cover_secure_url", length = 1000)
    private String coverSecureUrl;

    @Column(name = "start_at", nullable = false)
    private LocalDateTime startAt;

    @Column(name = "end_at", nullable = false)
    private LocalDateTime endAt;

    @Builder.Default
    @Column(name = "active", nullable = false)
    private boolean active = false;

    /**
     * «Enviar email al publicar la campaña». Desmarcada por defecto. Solo la puede cambiar quien tiene CAMPAIGN_SEND_EMAIL
     * (ADMIN). Se usa una sola vez: al publicar la campaña (y solo si ya esta vigente) se envia el correo y la casilla se
     * desmarca sola, para que despublicar y volver a publicar no repita el envio.
     */
    @Builder.Default
    @Column(name = "send_email_on_publish", nullable = false)
    private boolean sendEmailOnPublish = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Builder.Default
    @OneToMany(mappedBy = "campaign", fetch = FetchType.LAZY)
    private List<PromotionEntity> promotions = new ArrayList<>();

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now(AppTime.ARGENTINA);
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now(AppTime.ARGENTINA);
    }
}
