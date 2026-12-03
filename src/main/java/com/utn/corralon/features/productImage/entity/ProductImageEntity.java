package com.utn.corralon.features.productImage.entity;

import com.utn.corralon.features.product.entity.ProductEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UuidGenerator;

import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "productImages")
// Solo se actualizan las columnas cambiadas: una copia leida antes de un reemplazo no restaura referencias viejas.
@DynamicUpdate
public class ProductImageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Builder.Default
    @Column(name = "externalId", nullable = false, unique = true, updatable = false)
    @UuidGenerator
    private UUID externalId = UUID.randomUUID();

    /**
     * Igual a {@link #publicId} (la columna es NOT NULL). Las imagenes migradas conservan la ruta del archivo original.
     */
    @Column(name = "imagePath", nullable = false, length = 500)
    private String imagePath;

    /** Identificador del recurso en Cloudinary. */
    @Column(name = "publicId", unique = true, length = 255)
    private String publicId;

    /** URL https en Cloudinary: la que se publica. */
    @Column(name = "secureUrl", length = 1000)
    private String secureUrl;

    @Builder.Default
    @Column(name = "principal", nullable = false)
    private boolean principal = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productId", nullable = false)
    private ProductEntity product;
}
