package com.team.hotelbooking.media.infrastructure.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.media.domain.exception.MediaErrorCode;
import com.team.hotelbooking.media.domain.exception.MediaException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HexFormat;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Nén ảnh tải lên sang WebP")
class ImageIoWebpEncoderTests {
  private final ImageIoWebpEncoder encoder = new ImageIoWebpEncoder(16_000_000, 80);

  @Test
  @DisplayName("Nén JPEG thành WebP đọc được và giữ nguyên WebP khi tải lại")
  void compressesJpegOnlyOnce() throws IOException {
    byte[] jpeg = image("jpeg");
    byte[] webp = encoder.encode(jpeg);

    assertThat(webp.length).isLessThan(jpeg.length);
    assertThat(webp).startsWith((byte) 'R', (byte) 'I', (byte) 'F', (byte) 'F');
    BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(webp));
    assertThat(decoded.getWidth()).isEqualTo(96);
    assertThat(decoded.getHeight()).isEqualTo(60);
    assertThat(encoder.encode(webp)).isEqualTo(webp);
  }

  @Test
  @DisplayName("Giữ độ trong suốt của PNG")
  void preservesPngAlpha() throws IOException {
    byte[] webp = encoder.encode(image("png"));
    BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(webp));

    assertThat(decoded.getRGB(0, 0) >>> 24).isZero();
    assertThat(decoded.getRGB(10, 10) >>> 24).isEqualTo(128);
    assertThat(decoded.getRGB(50, 50) >>> 24).isEqualTo(255);
  }

  @Test
  @DisplayName("Xoay ảnh chụp dọc theo EXIF trước khi bỏ metadata JPEG")
  void appliesJpegOrientation() throws IOException {
    byte[] jpeg = image("jpeg");
    var photo = new ByteArrayOutputStream();
    photo.write(jpeg, 0, 2);
    // APP1 Exif, một thẻ Orientation = 6 (xoay phải 90 độ).
    photo.write(
        HexFormat.of()
            .parseHex("ffe100224578696600004d4d002a00000008000101120003000000010006000000000000"));
    photo.write(jpeg, 2, jpeg.length - 2);

    BufferedImage decoded =
        ImageIO.read(new ByteArrayInputStream(encoder.encode(photo.toByteArray())));

    assertThat(decoded.getWidth()).isEqualTo(60);
    assertThat(decoded.getHeight()).isEqualTo(96);
  }

  @Test
  @DisplayName("Từ chối dữ liệu hỏng, định dạng lạ và ảnh vượt giới hạn điểm ảnh")
  void rejectsInvalidImages() throws IOException {
    byte[] gif = image("gif");
    byte[] webp = encoder.encode(image("png"));
    for (byte[] content : new byte[][] {gif, new byte[] {1, 2, 3}}) {
      assertThatThrownBy(() -> encoder.encode(content))
          .isInstanceOfSatisfying(
              MediaException.class,
              e -> assertThat(e.code()).isEqualTo(MediaErrorCode.UNSUPPORTED_MEDIA_TYPE));
    }
    assertThatThrownBy(() -> new ImageIoWebpEncoder(100, 80).encode(webp))
        .isInstanceOfSatisfying(
            MediaException.class,
            e -> assertThat(e.code()).isEqualTo(MediaErrorCode.VALIDATION_FAILED));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 101})
  @DisplayName("Từ chối cấu hình chất lượng ngoài 1–100")
  void rejectsInvalidQuality(int quality) {
    assertThatThrownBy(() -> new ImageIoWebpEncoder(16_000_000, quality))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static byte[] image(String format) throws IOException {
    int type = format.equals("png") ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
    var image = new BufferedImage(96, 60, type);
    image.setRGB(10, 10, 0x80ff0000);
    image.setRGB(50, 50, 0xff00ff00);
    var output = new ByteArrayOutputStream();
    ImageIO.write(image, format, output);
    return output.toByteArray();
  }
}
