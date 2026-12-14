package com.utn.vinoteca.features.imageStorage.migration;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Descarga la URL (solo https) y exige 200, tipo image/* y, si se conoce, el mismo tamano que el original. */
public class HttpImageUrlVerifier implements ImageUrlVerifier {

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    @Override
    public Check verify(String secureUrl, long expectedBytes) {
        if (secureUrl == null || !secureUrl.startsWith("https://")) {
            return new Check(false, "La URL no es https");
        }

        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(secureUrl)).timeout(Duration.ofSeconds(30)).GET().build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            if (response.statusCode() != 200) {
                return new Check(false, "HTTP " + response.statusCode());
            }

            String type = response.headers().firstValue("content-type").orElse("");
            if (!type.startsWith("image/")) {
                return new Check(false, "Tipo de contenido inesperado: " + type);
            }

            if (expectedBytes >= 0 && response.body().length != expectedBytes) {
                return new Check(false, "Tamano distinto: " + response.body().length + " en vez de " + expectedBytes);
            }

            return new Check(true, "HTTP 200 " + type);
        } catch (IOException | IllegalArgumentException ex) {
            return new Check(false, "No se pudo descargar (" + ex.getClass().getSimpleName() + ")");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new Check(false, "Interrumpido");
        }
    }
}
