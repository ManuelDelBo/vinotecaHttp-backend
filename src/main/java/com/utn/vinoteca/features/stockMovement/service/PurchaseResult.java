package com.utn.vinoteca.features.stockMovement.service;

import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;

import java.math.BigDecimal;

public record PurchaseResult(ProductVariantEntity variant, BigDecimal previousAverageCost) {
}
