package com.team.hotelbooking.media.application.result;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.media.application.result.PublicHotelGalleryResult.Album;
import com.team.hotelbooking.media.application.result.PublicHotelGalleryResult.Image;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Tính bất biến và an toàn null của PublicHotelGalleryResult")
class PublicHotelGalleryResultTests {

  @Test
  @DisplayName("Chuyển danh sách ảnh/album null thành danh sách rỗng bất biến")
  void shouldConvertNullCollectionsToEmptyImmutableLists() {
    // Given / When
    PublicHotelGalleryResult gallery = new PublicHotelGalleryResult(UUID.randomUUID(), null, null);

    // Then
    assertThat(gallery.images()).isEmpty();
    assertThat(gallery.albums()).isEmpty();
  }

  @Test
  @DisplayName("Sao chép phòng thủ danh sách ảnh và album")
  void shouldDefensivelyCopyImagesAndAlbums() {
    // Given
    List<Image> mutableImages = new ArrayList<>();
    mutableImages.add(new Image(UUID.randomUUID(), null, 0, true));
    List<Album> mutableAlbums = new ArrayList<>();
    mutableAlbums.add(new Album(UUID.randomUUID(), "Tổng quan", null, 0));

    // When
    PublicHotelGalleryResult gallery =
        new PublicHotelGalleryResult(UUID.randomUUID(), mutableImages, mutableAlbums);
    mutableImages.clear();
    mutableAlbums.clear();

    // Then
    assertThat(gallery.images()).hasSize(1);
    assertThat(gallery.albums()).hasSize(1);
    assertThatThrownBy(() -> gallery.images().add(new Image(UUID.randomUUID(), null, 1, false)))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> gallery.albums().add(new Album(UUID.randomUUID(), "Phòng", null, 1)))
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
