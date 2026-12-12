package com.utn.corralon.features.payment.mercadopago;

import java.math.BigInteger;
import java.util.UUID;

/**
 * {@code items[].external_code} de Orders API: la documentacion admite hasta 30 caracteres y un UUID ocupa 36.
 * Son los 128 bits del UUID de la variante en base 36 (solo 0-9 y a-z), siempre 25 caracteres. Es reversible, asi que
 * no puede haber dos variantes con el mismo codigo.
 */
final class MercadoPagoItemCode {

    static final int LENGTH = 25;

    private static final BigInteger TWO_POW_64 = BigInteger.ONE.shiftLeft(64);

    private MercadoPagoItemCode() {
    }

    static String of(UUID variantId) {
        BigInteger value = unsigned(variantId.getMostSignificantBits()).shiftLeft(64)
                .add(unsigned(variantId.getLeastSignificantBits()));
        String digits = value.toString(Character.MAX_RADIX);
        return "0".repeat(LENGTH - digits.length()) + digits;
    }

    /** Para rastrear desde Mercado Pago a que variante corresponde un item. */
    static UUID variantId(String code) {
        BigInteger value = new BigInteger(code, Character.MAX_RADIX);
        return new UUID(value.shiftRight(64).longValue(), value.longValue());
    }

    private static BigInteger unsigned(long bits) {
        BigInteger value = BigInteger.valueOf(bits);
        return bits < 0 ? value.add(TWO_POW_64) : value;
    }
}
