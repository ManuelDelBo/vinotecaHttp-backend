package com.utn.corralon.features.stockMovement.service;

import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;

import java.math.BigDecimal;

public record PurchaseResult(ProductVariantEntity variant, BigDecimal previousAverageCost) {
}
