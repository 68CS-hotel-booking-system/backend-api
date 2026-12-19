package com.team.hotelbooking.media.infrastructure.integration;

import com.team.hotelbooking.media.application.port.WebpEncoder;
import com.team.hotelbooking.media.domain.exception.MediaErrorCode;
import com.team.hotelbooking.media.domain.exception.MediaException;
import dev.matrixlab.webp4j.WebPCodec;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class ImageIoWebpEncoder implements WebpEncoder {

  private static final int WEBP_MAX_DIMENSION = 16383;
  private final long maxPixels;
  private final int quality;

  public ImageIoWebpEncoder(
      @Value("${media.upload.max-pixels:16000000}") long maxPixels,
      @Value("${media.upload.webp-quality:80}") int quality) {

    if (maxPixels <= 0) {
      throw new IllegalArgumentException("media.upload.max-pixels phải lớn hơn 0.");
    }

    if (quality < 1 || quality > 100) {
      throw new IllegalArgumentException("media.upload.webp-quality phải từ 1 đến 100.");
    }
    this.maxPixels = maxPixels;
    this.quality = quality;
  }

  @Override
  public byte[] encode(byte[] content) {
    try (MemoryCacheImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {

      Iterator<ImageReader> readers = ImageIO.getImageReaders(input);

      if (!readers.hasNext()) {
        throw unsupported();
      }

      ImageReader reader = readers.next();

      try {
        reader.setInput(input, true, true);

        String format = reader.getFormatName().toUpperCase(Locale.ROOT);

        boolean jpeg = format.equals("JPEG") || format.equals("JPG");
        if (!jpeg && !format.equals("PNG") && !format.equals("WEBP")) {
          throw unsupported();
        }

        int width = reader.getWidth(0);
        int height = reader.getHeight(0);

        if (width <= 0
            || height <= 0
            || width > WEBP_MAX_DIMENSION
            || height > WEBP_MAX_DIMENSION
            || (long) width * height > maxPixels) {
          throw new MediaException(
              MediaErrorCode.VALIDATION_FAILED, "Kích thước ảnh không hợp lệ hoặc quá lớn.");
        }

        BufferedImage decoded = reader.read(0);

        if (decoded == null) {
          throw unsupported();
        }

        try {
          if (format.equals("WEBP")) {
            return content;
          }
          return encodeWebp(jpeg ? JpegOrientation.apply(decoded, content) : decoded);
        } finally {
          decoded.flush();
        }
      } finally {
        reader.dispose();
      }
    } catch (IOException | IllegalArgumentException exception) {
      throw unsupported();
    }
  }

  private byte[] encodeWebp(BufferedImage image) {
    try {
      return WebPCodec.encodeImage(image, quality);
    } catch (IOException exception) {
      throw new IllegalStateException("Không thể nén ảnh sang WebP.", exception);
    }
  }

  private static MediaException unsupported() {
    return new MediaException(MediaErrorCode.UNSUPPORTED_MEDIA_TYPE);
  }
}
