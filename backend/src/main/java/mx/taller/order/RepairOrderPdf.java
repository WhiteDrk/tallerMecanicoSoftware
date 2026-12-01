package mx.taller.order;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

final class RepairOrderPdf {
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT)
    .withZone(ZoneId.of("America/Mexico_City"));

  private RepairOrderPdf() {}

  static byte[] render(RepairOrderData.Detail order, boolean quotation) throws IOException {
    try (var document = new PDDocument(); var out = new ByteArrayOutputStream()) {
      try (var page = new Layout(document)) {
        var quote = order.quote();
        page.line(quotation ? "Cotización " + quote.folio() : "Comprobante de recepción", 20);
        page.line(order.workshop(), 14);
        page.line("Orden " + order.folio(), 12);
        page.line("Cliente: " + order.customer(), 11);
        page.line("Correo: " + order.email(), 11);
        page.line("Vehículo: " + order.vehicle(), 11);
        page.line("VIN: " + order.vin() + "    Placa: " + order.plate(), 11);
        page.line("Ingreso: " + date(order.receivedAt()), 11);
        page.line("Kilometraje de ingreso: " + (order.intake().mileage() == null ? "Sin captura" : order.intake().mileage() + " km"), 11);
        if (quotation) {
          page.line("Emisión: " + date(quote.issuedAt()), 11);
          page.line("Salida estimada: " + date(quote.estimatedExit()), 11);
          page.line("Tipo de servicio: " + quote.serviceType(), 11);
          page.line("Revisión y seguimiento: " + quote.reviewer(), 11);
          page.line("Informe del estado del vehículo", 14);
          page.line(quote.vehicleCondition(), 11);
          page.line("Diagnóstico", 14);
          page.line(quote.diagnosis(), 11);
          page.line("Especificaciones", 14);
          page.line(quote.specifications(), 11);
          page.line("Acciones realizadas", 14);
          page.line(quote.actionsPerformed(), 11);
          page.line("Partidas en MXN", 14);
          for (var item : quote.items()) {
            var subtotal = item.unitPrice().multiply(BigDecimal.valueOf(item.quantity()));
            String category = switch (item.type()) {
              case REFACCION -> "Refacción";
              case MANO_DE_OBRA -> "Mano de obra";
              case OTRO -> "Otro";
            };
            page.line(category + " · " + item.description(), 11);
            page.line(item.quantity() + " × $" + item.unitPrice().toPlainString() + " = $" + subtotal.toPlainString(), 11);
          }
          page.line("Total MXN $" + quote.total().toPlainString(), 15);
        } else {
          page.line("Datos de ingreso", 14);
          page.line(order.intake().notes(), 11);
        }
      }
      document.save(out);
      return out.toByteArray();
    }
  }

  private static String date(Instant timestamp) { return DATE.format(timestamp) + " · Ciudad de México"; }

  private static final class Layout implements AutoCloseable {
    private final PDDocument document;
    private final PDType0Font font;
    private PDPageContentStream stream;
    private float y;

    Layout(PDDocument document) throws IOException {
      this.document = document;
      try (var resource = RepairOrderPdf.class.getResourceAsStream(
          "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
        if (resource == null) throw new IOException("Tipografía PDF no disponible");
        font = PDType0Font.load(document, resource);
      }
      newPage();
    }

    void line(String value, int size) throws IOException {
      for (String paragraph : value.split("\\R", -1)) {
        StringBuilder row = new StringBuilder();
        float width = 0;
        for (int offset = 0; offset < paragraph.length();) {
          int codePoint = paragraph.codePointAt(offset);
          offset += Character.charCount(codePoint);
          String glyph = Character.isISOControl(codePoint) ? " " : new String(Character.toChars(codePoint));
          float advance;
          try {
            advance = textWidth(glyph, size);
          } catch (IllegalArgumentException unsupported) {
            glyph = "?";
            advance = textWidth(glyph, size);
          }
          if (width + advance > 500 && !row.isEmpty()) {
            draw(row.toString(), size);
            row.setLength(0);
            width = 0;
          }
          row.append(glyph);
          width += advance;
        }
        draw(row.toString(), size);
      }
      y -= 4;
    }

    private float textWidth(String text, int size) throws IOException { return font.getStringWidth(text) * size / 1000; }

    private void draw(String text, int size) throws IOException {
      if (y < 56) newPage();
      stream.beginText();
      stream.setFont(font, size);
      stream.newLineAtOffset(47, y);
      stream.showText(text);
      stream.endText();
      y -= size + 5;
    }

    private void newPage() throws IOException {
      close();
      var page = new PDPage(PDRectangle.A4);
      document.addPage(page);
      stream = new PDPageContentStream(document, page);
      y = 788;
    }

    @Override public void close() throws IOException {
      if (stream != null) {
        stream.close();
        stream = null;
      }
    }
  }
}
