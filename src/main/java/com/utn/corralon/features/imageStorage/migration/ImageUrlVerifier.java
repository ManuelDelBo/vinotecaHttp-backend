package com.utn.corralon.features.imageStorage.migration;

/** Comprueba que una URL publicada entregue realmente una imagen. */
public interface ImageUrlVerifier {

    record Check(boolean ok, String detail) {
    }

    /** @param expectedBytes tamano del archivo original, o -1 si no se conoce. */
    Check verify(String secureUrl, long expectedBytes);
}
