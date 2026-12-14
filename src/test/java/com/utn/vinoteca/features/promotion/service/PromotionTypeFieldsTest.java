package com.utn.vinoteca.features.promotion.service;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.features.pricing.engine.PromotionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Campos que exige cada tipo de promocion (la misma regla que los CHECK de la V7, validada antes por la aplicacion). */
class PromotionTypeFieldsTest {

    private static void validate(PromotionType type, String value, Integer buy, Integer pay) {
        PromotionService.validateTypeFields(type, value == null ? null : new BigDecimal(value), buy, pay);
    }

    @Test
    void percentOff_acceptsUpTo100() {
        assertThatCode(() -> validate(PromotionType.PERCENT_OFF, "15", null, null)).doesNotThrowAnyException();
        assertThatCode(() -> validate(PromotionType.PERCENT_OFF, "100", null, null)).doesNotThrowAnyException();
        assertThatCode(() -> validate(PromotionType.PERCENT_OFF, "0.01", null, null)).doesNotThrowAnyException();
    }

    @Test
    void percentOff_rejectsZeroNegativeOver100MissingAndThreeDecimals() {
        assertThatThrownBy(() -> validate(PromotionType.PERCENT_OFF, "0", null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.PERCENT_OFF, "-5", null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.PERCENT_OFF, "100.01", null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.PERCENT_OFF, null, null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.PERCENT_OFF, "10.123", null, null)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void amountOff_needsAPositiveAmountWithTwoDecimalsAtMost() {
        assertThatCode(() -> validate(PromotionType.AMOUNT_OFF, "500", null, null)).doesNotThrowAnyException();
        assertThatCode(() -> validate(PromotionType.AMOUNT_OFF, "500.50", null, null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> validate(PromotionType.AMOUNT_OFF, "0", null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.AMOUNT_OFF, "1.005", null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.AMOUNT_OFF, "1000000000", null, null)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void fixedPrice_hasNoGeneralValueNorQuantities() {
        assertThatCode(() -> validate(PromotionType.FIXED_PRICE, null, null, null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> validate(PromotionType.FIXED_PRICE, "10", null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.FIXED_PRICE, null, 2, 1)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void buyXPayY_acceptsTwoForOneAndThreeForTwo() {
        assertThatCode(() -> validate(PromotionType.BUY_X_PAY_Y, null, 2, 1)).doesNotThrowAnyException();
        assertThatCode(() -> validate(PromotionType.BUY_X_PAY_Y, null, 3, 2)).doesNotThrowAnyException();
    }

    @Test
    void buyXPayY_rejectsNothingFreeNothingPaidMissingAndValue() {
        assertThatThrownBy(() -> validate(PromotionType.BUY_X_PAY_Y, null, 2, 2)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.BUY_X_PAY_Y, null, 3, 0)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.BUY_X_PAY_Y, null, 1, 1)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.BUY_X_PAY_Y, null, null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.BUY_X_PAY_Y, null, 101, 1)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> validate(PromotionType.BUY_X_PAY_Y, "10", 2, 1)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void typeIsMandatory() {
        assertThatThrownBy(() -> validate(null, null, null, null)).isInstanceOf(BadRequestException.class);
    }
}
