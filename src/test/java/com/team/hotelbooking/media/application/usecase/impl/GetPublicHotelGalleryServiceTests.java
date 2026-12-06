package com.team.hotelbooking.media.application.usecase.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.team.hotelbooking.media.application.port.HotelImageAccess;
import com.team.hotelbooking.media.domain.exception.MediaErrorCode;
import com.team.hotelbooking.media.domain.exception.MediaException;
import com.team.hotelbooking.media.domain.model.HotelImage;
import com.team.hotelbooking.media.domain.model.HotelImageAlbum;
import com.team.hotelbooking.media.domain.repository.HotelImageAlbumRepository;
import com.team.hotelbooking.media.domain.repository.HotelImageRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Thư viện công khai chỉ gồm ảnh và album được phép hiển thị")
class GetPublicHotelGalleryServiceTests {
  @Mock private HotelImageAccess hotels;
  @Mock private HotelImageRepository images;
  @Mock private HotelImageAlbumRepository albums;

  @Test
  @DisplayName("Khách sạn chưa công khai trả RESOURCE_NOT_FOUND trước khi đọc ảnh")
  void shouldHideGalleryWhenHotelIsUnpublished() {
    // Given
    UUID hotelId = UUID.randomUUID();
    var service = new GetPublicHotelGalleryService(hotels, images, albums);

    // When / Then
    assertThatThrownBy(() -> service.execute(hotelId))
        .isInstanceOfSatisfying(
            MediaException.class,
            error -> assertThat(error.code()).isEqualTo(MediaErrorCode.RESOURCE_NOT_FOUND));
    then(images).shouldHaveNoInteractions();
    then(albums).shouldHaveNoInteractions();
  }

  @Test
  @DisplayName("Chỉ trả album có ảnh công khai và giữ thông tin ảnh bìa")
  void shouldReturnOnlyPopulatedAlbumsWhenPublicImagesExist() {
    // Given
    UUID hotelId = UUID.randomUUID();
    UUID visibleAlbum = UUID.randomUUID();
    UUID emptyAlbum = UUID.randomUUID();
    UUID photo = UUID.randomUUID();
    Instant now = Instant.parse("2026-11-15T00:00:00Z");
    given(hotels.isPublished(hotelId)).willReturn(true);
    given(images.findPublicByHotelId(hotelId))
        .willReturn(List.of(new HotelImage(photo, visibleAlbum, 0, true)));
    given(albums.findByHotelId(hotelId))
        .willReturn(
            List.of(
                new HotelImageAlbum(visibleAlbum, hotelId, "Sảnh", null, 0, now, now),
                new HotelImageAlbum(emptyAlbum, hotelId, "Trống", null, 1, now, now)));

    // When
    var result = new GetPublicHotelGalleryService(hotels, images, albums).execute(hotelId);

    // Then
    assertThat(result.hotelId()).isEqualTo(hotelId);
    assertThat(result.images()).hasSize(1);
    assertThat(result.images().getFirst().mediaId()).isEqualTo(photo);
    assertThat(result.images().getFirst().albumId()).isEqualTo(visibleAlbum);
    assertThat(result.images().getFirst().cover()).isTrue();
    assertThat(result.albums()).extracting(album -> album.id()).containsExactly(visibleAlbum);
  }
}
