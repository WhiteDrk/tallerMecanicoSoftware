package mx.taller.order;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import javax.imageio.ImageIO;
import org.springframework.web.multipart.MultipartFile;

final class RepairOrderPhoto {
  private static final int MAX_BYTES = 7 * 1024 * 1024;
  private static final long MAX_PIXELS = 20_000_000;

  private RepairOrderPhoto() {}

  static RepairOrderData.Photo validate(MultipartFile upload) {
    if (upload.isEmpty() || upload.getSize() > MAX_BYTES)
      throw RepairOrderFacade.invalid("Adjunta una fotografía de hasta 7 MiB");
    try (var data = upload.getInputStream();
         var image = new javax.imageio.stream.MemoryCacheImageInputStream(data)) {
      var readers = ImageIO.getImageReaders(image);
      if (!readers.hasNext()) throw RepairOrderFacade.invalid("Adjunta una imagen JPEG o PNG válida");
      var reader = readers.next();
      try {
        String format = reader.getFormatName().toLowerCase(Locale.ROOT);
        if (!format.equals("jpeg") && !format.equals("png"))
          throw RepairOrderFacade.invalid("Solo se permiten imágenes JPEG y PNG");
        String type = "image/" + format;
        if (!type.equals(upload.getContentType()))
          throw RepairOrderFacade.invalid("El tipo declarado no coincide con la imagen");
        reader.setInput(image, true, true);
        if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS)
          throw RepairOrderFacade.invalid("La imagen supera los 20 megapíxeles");
        var output = new ByteArrayOutputStream();
        ImageIO.write(reader.read(0), format, output);
        if (output.size() == 0 || output.size() > MAX_BYTES)
          throw RepairOrderFacade.invalid("La fotografía procesada no puede superar 7 MiB");
        return new RepairOrderData.Photo(type, output.toByteArray());
      } finally {
        reader.dispose();
      }
    } catch (IOException | IllegalArgumentException error) {
      throw RepairOrderFacade.invalid("La fotografía está dañada o no se pudo procesar");
    }
  }
}
