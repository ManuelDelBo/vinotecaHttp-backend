package com.utn.corralon.features.order.receipt;

import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Dibuja el comprobante en A4. El PDF se arma en memoria. No lleva fecha de emision: siempre muestra lo mismo. */
@Component
public class OrderReceiptPdfRenderer {

    static final String UNAVAILABLE = "No disponible";

    private static final Locale ES_AR = Locale.of("es", "AR");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", ES_AR);

    private static final Font BRAND = new Font(Font.HELVETICA, 18, Font.BOLD);
    private static final Font TITLE = new Font(Font.HELVETICA, 12, Font.BOLD);
    private static final Font TEXT = new Font(Font.HELVETICA, 10);
    private static final Font BOLD = new Font(Font.HELVETICA, 10, Font.BOLD);
    private static final Font SMALL = new Font(Font.HELVETICA, 8, Font.ITALIC);

    public byte[] render(OrderReceiptData data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        try (Document document = new Document(PageSize.A4, 40, 40, 40, 40)) {
            PdfWriter.getInstance(document, out);
            document.addTitle("Comprobante de compra #" + data.orderNumber());
            document.open();

            header(document, data);
            operation(document, data);
            document.add(items(data));
            document.add(totals(data));

            Paragraph footer = new Paragraph("ID completo del pedido: " + data.orderExternalId(), SMALL);
            footer.setSpacingBefore(24);
            document.add(footer);
        }

        return out.toByteArray();
    }

    private void header(Document document, OrderReceiptData data) {
        document.add(new Paragraph("Vinoteca HTTP", BRAND));
        document.add(new Paragraph("Comprobante de compra - Pedido #" + data.orderNumber(), TITLE));
        document.add(new Paragraph("Documento interno. No válido como factura.", SMALL));
    }

    private void operation(Document document, OrderReceiptData data) {
        Paragraph block = new Paragraph();
        block.setSpacingBefore(14);
        block.setLeading(15);
        line(block, "Fecha de compra: ", date(data.purchasedAt()));
        line(block, "Fecha de confirmación: ", date(data.confirmedAt()));
        line(block, "Cliente: ", text(data.customerName()));
        line(block, "Email: ", text(data.customerEmail()));
        line(block, "Método de pago: ", text(data.paymentMethod()) + " (aprobado)");

        OrderReceiptData.Delivery delivery = data.delivery();
        if (delivery.toAddress()) {
            line(block, "Entrega: ", "Envío a domicilio");
            line(block, "Dirección: ", text(delivery.address()));
        } else {
            line(block, "Entrega: ", "Retiro en el local");
        }

        document.add(block);
    }

    private static void line(Paragraph block, String label, String value) {
        block.add(new Phrase(label, BOLD));
        block.add(new Phrase(value + "\n", TEXT));
    }

    private PdfPTable items(OrderReceiptData data) {
        PdfPTable table = new PdfPTable(new float[]{40, 8, 18, 16, 18});
        table.setWidthPercentage(100);
        table.setSpacingBefore(14);
        // El encabezado se repite en cada pagina.
        table.setHeaderRows(1);

        header(table, "Producto / variante", Element.ALIGN_LEFT);
        header(table, "Cant.", Element.ALIGN_RIGHT);
        header(table, "Precio de lista", Element.ALIGN_RIGHT);
        header(table, "Descuento", Element.ALIGN_RIGHT);
        header(table, "Subtotal", Element.ALIGN_RIGHT);

        for (OrderReceiptData.Line item : data.lines()) {
            StringBuilder description = new StringBuilder()
                    .append(item.productName() == null ? "Producto: " + UNAVAILABLE : item.productName())
                    .append('\n')
                    .append(item.variant() == null ? "Variante: " + UNAVAILABLE : item.variant());
            if (item.promotion() != null) {
                description.append('\n').append(item.promotion());
            }
            if (item.recordedUnitPrice() != null) {
                description.append("\nPrecio unitario registrado: ").append(money(item.recordedUnitPrice()));
            }

            cell(table, description.toString(), Element.ALIGN_LEFT);
            cell(table, String.valueOf(item.quantity()), Element.ALIGN_RIGHT);
            cell(table, money(item.originalUnitPrice()), Element.ALIGN_RIGHT);
            cell(table, discount(item.discount()), Element.ALIGN_RIGHT);
            cell(table, money(item.subtotal()), Element.ALIGN_RIGHT);
        }

        return table;
    }

    private PdfPTable totals(OrderReceiptData data) {
        PdfPTable table = new PdfPTable(new float[]{70, 30});
        table.setWidthPercentage(65);
        table.setHorizontalAlignment(Element.ALIGN_RIGHT);
        table.setSpacingBefore(10);
        table.setKeepTogether(true);

        total(table, "Subtotal sin descuentos", money(data.itemsOriginalTotal()), TEXT);
        total(table, "Descuentos", discount(data.discountTotal()), TEXT);
        total(table, "Total abonado", money(data.amountPaid()), TITLE);

        return table;
    }

    private static void header(PdfPTable table, String text, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, BOLD));
        cell.setHorizontalAlignment(alignment);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setPadding(5);
        table.addCell(cell);
    }

    private static void cell(PdfPTable table, String text, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, TEXT));
        cell.setHorizontalAlignment(alignment);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderWidthBottom(0.25f);
        cell.setPadding(5);
        // Interlineado para las celdas de varias lineas (nombre, variante y promocion).
        cell.setLeading(0, 1.3f);
        table.addCell(cell);
    }

    private static void total(PdfPTable table, String label, String value, Font font) {
        for (String text : new String[]{label, value}) {
            PdfPCell cell = new PdfPCell(new Phrase(text, font));
            cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
            cell.setBorder(Rectangle.NO_BORDER);
            cell.setPadding(3);
            table.addCell(cell);
        }
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? UNAVAILABLE : value;
    }

    private static String date(LocalDateTime value) {
        return value == null ? UNAVAILABLE : DATE_TIME.format(value);
    }

    private static String money(BigDecimal amount) {
        // El espacio que usa es-AR es "no separable"; se reemplaza por uno comun, igual que en los correos.
        return amount == null ? UNAVAILABLE : NumberFormat.getCurrencyInstance(ES_AR).format(amount).replace(' ', ' ');
    }

    private static String discount(BigDecimal amount) {
        return amount != null && amount.signum() > 0 ? "-" + money(amount) : money(amount);
    }
}
