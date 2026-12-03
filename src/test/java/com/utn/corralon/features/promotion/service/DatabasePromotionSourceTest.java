package com.utn.corralon.features.promotion.service;

import com.utn.corralon.features.pricing.engine.PromotionRule;
import com.utn.corralon.features.pricing.engine.PromotionType;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.promotion.entity.PromotionEntity;
import com.utn.corralon.features.promotion.entity.PromotionVariantEntity;
import com.utn.corralon.features.promotion.repository.PromotionScopeRepository;
import com.utn.corralon.features.promotion.repository.PromotionVariantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DatabasePromotionSourceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);

    @Mock
    private PromotionVariantRepository repository;

    @Mock
    private PromotionScopeRepository scopeRepository;

    private static ProductVariantEntity variant(long id) {
        return ProductVariantEntity.builder().id(id).externalId(UUID.randomUUID()).price(new BigDecimal("100.00")).build();
    }

    private static PromotionVariantEntity row(long promotionId, PromotionType type, String value, Integer buy,
                                              Integer pay, String fixedPrice, ProductVariantEntity variant) {
        PromotionEntity promotion = PromotionEntity.builder()
                .id(promotionId).name("P" + promotionId).type(type)
                .discountValue(value == null ? null : new BigDecimal(value)).buyQty(buy).payQty(pay).build();

        return PromotionVariantEntity.builder().promotion(promotion).variant(variant)
                .fixedPrice(fixedPrice == null ? null : new BigDecimal(fixedPrice)).build();
    }

    @Test
    void groupsRulesByVariantExternalIdWithASingleQueryAndPassesNowThrough() {
        ProductVariantEntity first = variant(1);
        ProductVariantEntity second = variant(2);

        when(repository.findCurrentForVariants(any(), eq(NOW))).thenReturn(List.of(
                row(10, PromotionType.PERCENT_OFF, "20", null, null, null, first),
                row(11, PromotionType.BUY_X_PAY_Y, null, 2, 1, null, first),
                row(12, PromotionType.FIXED_PRICE, null, null, null, "70.00", second)));

        Map<UUID, List<PromotionRule>> result = new DatabasePromotionSource(new PromotionResolver(repository, scopeRepository))
                .promotionsFor(List.of(first, second), NOW);

        assertThat(result.get(first.getExternalId())).extracting(PromotionRule::id).containsExactlyInAnyOrder(10L, 11L);
        assertThat(result.get(second.getExternalId())).extracting(PromotionRule::id).containsExactly(12L);
        verify(repository, times(1)).findCurrentForVariants(any(), any());
        verify(scopeRepository, times(1)).findCurrentMatches(any(), any());
    }

    @Test
    void noVariantsMeansNoQuery() {
        assertThat(new DatabasePromotionSource(new PromotionResolver(repository, scopeRepository)).promotionsFor(List.of(), NOW)).isEmpty();
        verify(repository, never()).findCurrentForVariants(any(), any());
        verify(scopeRepository, never()).findCurrentMatches(any(), any());
    }

    @Test
    void aMalformedPromotionIsIgnoredInsteadOfBreakingThePrices() {
        ProductVariantEntity first = variant(1);

        when(repository.findCurrentForVariants(any(), any())).thenReturn(List.of(
                row(10, PromotionType.FIXED_PRICE, null, null, null, null, first),
                row(11, PromotionType.PERCENT_OFF, "20", null, null, null, first)));

        Map<UUID, List<PromotionRule>> result = new DatabasePromotionSource(new PromotionResolver(repository, scopeRepository)).promotionsFor(List.of(first), NOW);

        assertThat(result.get(first.getExternalId())).extracting(PromotionRule::id).containsExactly(11L);
    }

    @Test
    void aPerUnitDiscountThatLeavesTheVariantFreeIsIgnored() {
        ProductVariantEntity first = variant(1);

        when(repository.findCurrentForVariants(any(), any())).thenReturn(List.of(
                row(10, PromotionType.AMOUNT_OFF, "100.00", null, null, null, first),
                row(11, PromotionType.AMOUNT_OFF, "99.99", null, null, null, first)));

        Map<UUID, List<PromotionRule>> result = new DatabasePromotionSource(new PromotionResolver(repository, scopeRepository))
                .promotionsFor(List.of(first), NOW);

        assertThat(result.get(first.getExternalId())).extracting(PromotionRule::id).containsExactly(11L);
    }

    @Test
    void aVariantMatchedByAPointRowAndByAScopeOfTheSamePromotionIsNotDuplicated() {
        ProductVariantEntity first = variant(1);
        PromotionVariantEntity point = row(10, PromotionType.PERCENT_OFF, "20", null, null, null, first);

        when(repository.findCurrentForVariants(any(), any())).thenReturn(List.of(point));
        when(scopeRepository.findCurrentMatches(any(), any())).thenReturn(List.of(
                new Object[]{1L, point.getPromotion()}, new Object[]{1L, point.getPromotion()}));

        Map<UUID, List<PromotionRule>> result = new DatabasePromotionSource(new PromotionResolver(repository, scopeRepository))
                .promotionsFor(List.of(first), NOW);

        assertThat(result.get(first.getExternalId())).hasSize(1);
    }
}
