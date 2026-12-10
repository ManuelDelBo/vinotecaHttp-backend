package com.utn.corralon.features.order.receipt;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrderReceiptPdfRendererTest {

    private static final UUID ORDER = UUID.fromString("a1b2c3d4-0000-4000-8000-000000000001");

    private final OrderReceiptPdfRenderer renderer = new OrderReceiptPdfRenderer();

    @Test
    void showsTheWholeOperation() throws IOException {
        String text = textOf(renderer.render(data(
                new OrderReceiptData.Delivery(true, "San Martín 123, piso 2, Mar del Plata (CP 7600)"),
                List.of(new OrderReceiptData.Line("Malbec Año Ñandú", "750 ml", 2, new BigDecimal("1500.00"), null,
                        new BigDecimal("300.00"), new BigDecimal("2700.00"), "Promoción: 10% OFF")),
                LocalDateTime.of(2026, 12, 10, 16, 9))));

        assertThat(text).contains("Vinoteca HTTP", "Pedido #A1B2C3D4", "No válido como factura",
                "10/12/2026 16:08", "10/12/2026 16:09", "Ana López", "ana@test.com", "Mercado Pago (aprobado)",
                "San Martín 123", "Malbec Año Ñandú", "750 ml", "Promoción: 10% OFF", "$ 1.500,00", "-$ 300,00",
                "$ 2.700,00", "Total abonado", ORDER.toString());
        assertThat(text).doesNotContain(OrderReceiptPdfRenderer.UNAVAILABLE);
    }

    @Test
    void sayswhatWasNotRecorded_insteadOfFillingItIn() throws IOException {
        String text = textOf(renderer.render(new OrderReceiptData(ORDER, LocalDateTime.of(2025, 1, 5, 10, 0), null,
                "Ana López", null, "Transferencia bancaria", new OrderReceiptData.Delivery(true, null),
                List.of(new OrderReceiptData.Line(null, null, 1, null, new BigDecimal("990.00"), null,
                        new BigDecimal("990.00"), null)),
                null, null, new BigDecimal("990.00"))));

        assertThat(text).contains("Fecha de confirmación: No disponible", "Email: No disponible",
                "Dirección: No disponible", "Producto: No disponible", "Variante: No disponible",
                "Precio unitario registrado: $ 990,00");
    }

    @Test
    void longPurchases_continueOnMorePagesRepeatingTheTableHeader() throws IOException {
        var line = new OrderReceiptData.Line("Vino", "750 ml", 1, BigDecimal.TEN, null, BigDecimal.ZERO,
                BigDecimal.TEN, null);
        byte[] pdf = renderer.render(data(new OrderReceiptData.Delivery(false, null),
                Collections.nCopies(60, line), LocalDateTime.of(2026, 12, 10, 16, 9)));

        PdfReader reader = new PdfReader(pdf);
        assertThat(reader.getNumberOfPages()).isGreaterThan(1);
        PdfTextExtractor extractor = new PdfTextExtractor(reader);
        assertThat(extractor.getTextFromPage(2)).contains("Producto / variante");
        assertThat(extractor.getTextFromPage(reader.getNumberOfPages())).contains("Total abonado");
        reader.close();
    }

    private static OrderReceiptData data(OrderReceiptData.Delivery delivery, List<OrderReceiptData.Line> lines,
                                         LocalDateTime confirmedAt) {
        return new OrderReceiptData(ORDER, LocalDateTime.of(2026, 12, 10, 16, 8), confirmedAt, "Ana López",
                "ana@test.com", "Mercado Pago", delivery, lines, new BigDecimal("3000.00"), new BigDecimal("300.00"),
                new BigDecimal("2700.00"));
    }

    private static String textOf(byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        StringBuilder text = new StringBuilder();
        PdfTextExtractor extractor = new PdfTextExtractor(reader);
        for (int page = 1; page <= reader.getNumberOfPages(); page++) {
            text.append(extractor.getTextFromPage(page)).append(' ');
        }
        reader.close();
        // El extractor separa en lineas y espacios segun la posicion: se normaliza antes de comparar.
        return text.toString().replaceAll("\\s+", " ");
    }
}
