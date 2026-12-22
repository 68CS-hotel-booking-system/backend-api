package com.team.hotelbooking.media.infrastructure.integration;

import com.twelvemonkeys.imageio.metadata.jpeg.JPEG;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegmentUtil;
import com.twelvemonkeys.imageio.metadata.tiff.TIFF;
import com.twelvemonkeys.imageio.metadata.tiff.TIFFReader;
import java.awt.geom.AffineTransform;
import java.awt.image.AffineTransformOp;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.stream.MemoryCacheImageInputStream;

final class JpegOrientation {
  private JpegOrientation() {}

  // Áp dụng hướng chụp trước khi bộ mã hóa bỏ EXIF.
  static BufferedImage apply(BufferedImage image, byte[] jpeg) {
    int w = image.getWidth();
    int h = image.getHeight();
    AffineTransform transform =
        switch (orientation(jpeg)) {
          case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
          case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
          case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
          case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
          case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
          case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
          case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
          default -> null;
        };
    if (transform == null) {
      return image;
    }
    return new AffineTransformOp(transform, AffineTransformOp.TYPE_NEAREST_NEIGHBOR)
        .filter(image, null);
  }

  private static int orientation(byte[] jpeg) {
    try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))) {
      var segments = JPEGSegmentUtil.readSegments(input, JPEG.APP1, "Exif");
      if (!segments.isEmpty()) {
        var data = segments.getFirst().data();
        // Bỏ byte đệm sau Exif để các offset của TIFF bắt đầu từ 0.
        data.skipNBytes(1);
        try (var exif = new MemoryCacheImageInputStream(data)) {
          var tag = new TIFFReader().read(exif).getEntryById(TIFF.TAG_ORIENTATION);
          if (tag != null && tag.getValue() instanceof Number value) {
            return value.intValue();
          }
        }
      }
    } catch (IOException | IllegalArgumentException ignored) {
      // EXIF hỏng không làm mất ảnh JPEG đã giải mã được.
    }
    return 1;
  }
}
