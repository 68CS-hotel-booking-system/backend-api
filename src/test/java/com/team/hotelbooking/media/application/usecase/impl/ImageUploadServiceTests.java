package com.team.hotelbooking.media.application.usecase.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.media.application.command.UploadHotelImageCommand;
import com.team.hotelbooking.media.application.command.UploadUserAvatarCommand;
import com.team.hotelbooking.media.application.port.HotelImageAccess;
import com.team.hotelbooking.media.application.port.ObjectStorage;
import com.team.hotelbooking.media.application.port.WebpEncoder;
import com.team.hotelbooking.media.domain.exception.MediaErrorCode;
import com.team.hotelbooking.media.domain.exception.MediaException;
import com.team.hotelbooking.media.domain.model.MediaObject;
import com.team.hotelbooking.media.domain.repository.MediaRepository;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Lưu dữ liệu WebP sau khi nén")
class ImageUploadServiceTests {
  @Mock MediaRepository media;
  @Mock HotelImageAccess hotels;
  @Mock WebpEncoder encoder;
  @Mock ObjectStorage storage;
  private final UUID user = UUID.randomUUID();
  private final UUID hotel = UUID.randomUUID();
  private final byte[] original = {1, 2, 3};
  private final byte[] webp = {4, 5};
  private ImageUploadService service;

  @BeforeEach
  void setUp() {
    service =
        new ImageUploadService(
            media,
            hotels,
            encoder,
            storage,
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
            "test",
            100);
  }

  @Test
  @DisplayName("Ảnh khách sạn dùng cùng dữ liệu WebP cho R2, checksum, dung lượng và phản hồi")
  void storesEncodedHotelImage() throws Exception {
    given(encoder.encode(original)).willReturn(webp);

    var result = service.execute(new UploadHotelImageCommand(user, hotel, "room.jpg", original));

    then(hotels).should().requireUpload(user, hotel);
    var captor = ArgumentCaptor.forClass(MediaObject.class);
    then(media).should().add(captor.capture());
    var saved = captor.getValue();
    assertThat(saved.originalFilename()).isEqualTo("room.jpg");
    assertThat(saved.objectKey()).isEqualTo("hotels/" + hotel + "/images/" + result.id() + ".webp");
    assertThat(saved.contentType()).isEqualTo("image/webp");
    assertThat(saved.sizeBytes()).isEqualTo(webp.length);
    assertThat(saved.checksumSha256())
        .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(webp)));
    then(storage).should().upload(saved.objectKey(), webp, "image/webp");
    then(media).should().markReady(result.id());
    assertThat(result.contentType()).isEqualTo("image/webp");
    assertThat(result.sizeBytes()).isEqualTo(webp.length);
    assertThat(result.status()).isEqualTo("READY");
  }

  @Test
  @DisplayName("Avatar dùng chung bộ nén và đúng thư mục của người dùng")
  void storesEncodedAvatar() {
    given(encoder.encode(original)).willReturn(webp);

    var result = service.execute(new UploadUserAvatarCommand(user, "avatar.png", original));

    then(storage)
        .should()
        .upload("users/" + user + "/avatars/" + result.id() + ".webp", webp, "image/webp");
    verifyNoInteractions(hotels);
  }

  @Test
  @DisplayName("Kiểm tra dung lượng trước và sau khi nén, không tạo bản ghi khi vượt giới hạn")
  void rejectsOversizedImages() {
    assertThatThrownBy(
            () -> service.execute(new UploadUserAvatarCommand(user, "large.png", new byte[101])))
        .isInstanceOfSatisfying(
            MediaException.class,
            e -> assertThat(e.code()).isEqualTo(MediaErrorCode.PAYLOAD_TOO_LARGE));
    verifyNoInteractions(encoder);
    given(encoder.encode(original)).willReturn(new byte[101]);
    assertThatThrownBy(
            () -> service.execute(new UploadUserAvatarCommand(user, "large.png", original)))
        .isInstanceOfSatisfying(
            MediaException.class,
            e -> assertThat(e.code()).isEqualTo(MediaErrorCode.PAYLOAD_TOO_LARGE));
    verifyNoInteractions(media, storage);
  }

  @Test
  @DisplayName("Nén thất bại không tạo bản ghi chờ hoặc tải ảnh gốc lên R2")
  void failsBeforeSideEffects() {
    given(encoder.encode(original)).willThrow(new IllegalStateException());
    assertThatThrownBy(
            () -> service.execute(new UploadUserAvatarCommand(user, "photo.png", original)))
        .isInstanceOf(IllegalStateException.class);
    verifyNoInteractions(media, storage);
  }
}
