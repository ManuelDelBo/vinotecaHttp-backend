package com.utn.vinoteca.features.product.mapper;

import com.utn.vinoteca.features.brand.entity.BrandEntity;
import com.utn.vinoteca.features.category.entity.CategoryEntity;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.productImage.entity.ProductImageEntity;
import com.utn.vinoteca.features.productImage.mapper.ProductImageMapper;
import com.utn.vinoteca.features.supplier.entity.SupplierEntity;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** La imagen principal publicada es siempre una URL de Cloudinary; una fila sin URL nunca rompe el catalogo. */
class ProductMapperImageTest {

    private final ProductMapper mapper = new ProductMapper(new ModelMapper(), new ProductImageMapper());

    @Test
    void thePrincipalImagePathIsThePrincipalSecureUrl() {
        var response = mapper.toResponse(product(
                image(1L, false, "https://res.cloudinary.com/demo/a"),
                image(2L, true, "https://res.cloudinary.com/demo/b")));

        assertThat(response.getPrincipalImagePath()).isEqualTo("https://res.cloudinary.com/demo/b");
    }

    @Test
    void aPrincipalImageWithoutUrlFallsBackToAnotherOne() {
        var response = mapper.toResponse(product(
                image(1L, true, null),
                image(2L, false, "https://res.cloudinary.com/demo/b")));

        assertThat(response.getPrincipalImagePath()).isEqualTo("https://res.cloudinary.com/demo/b");
    }

    @Test
    void imagesWithoutAnyUrlLeaveTheProductWithoutPrincipalImage() {
        var response = mapper.toResponse(product(image(1L, true, null)));

        assertThat(response.getPrincipalImagePath()).isNull();
        assertThat(response.getImages()).hasSize(1);
    }

    private static ProductImageEntity image(Long id, boolean principal, String secureUrl) {
        return ProductImageEntity.builder().id(id).imagePath("products/" + id + ".png").principal(principal)
                .secureUrl(secureUrl).build();
    }

    private static ProductEntity product(ProductImageEntity... images) {
        return ProductEntity.builder()
                .name("Vino")
                .supplier(SupplierEntity.builder().name("Proveedor").build())
                .category(CategoryEntity.builder().name("Categoria").build())
                .brand(BrandEntity.builder().name("Marca").build())
                .productImages(List.of(images))
                .build();
    }
}
