package com.grabpic.backend.service;

import com.grabpic.backend.config.properties.GcpStorageProperties;
import com.grabpic.backend.config.properties.StorageProperties;
import com.grabpic.backend.dto.response.PhotoUrlResponseDto;
import com.grabpic.backend.dto.response.UploadResponseDto;
import com.grabpic.backend.entity.AssetDetails;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.exception.ResourceNotFoundException;
import com.grabpic.backend.exception.StorageSigningException;
import com.grabpic.backend.repository.AssetRepository;
import com.grabpic.backend.repository.EventPhotographerRepository;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.repository.FaceEmbeddingRepository;
import com.grabpic.backend.service.impl.PhotoServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PhotoServiceTest {

    @Mock
    private AssetRepository assetRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private EventPhotographerRepository eventPhotographerRepository;

    @Mock
    private FaceEmbeddingRepository faceEmbeddingRepository;

    @Mock
    private StorageService storageService;

    private GcpStorageProperties gcpStorageProperties;
    private StorageProperties storageProperties;
    private PhotoServiceImpl photoService;

    private final Long eventId = 1L;
    private final Long subEventId = 2L;
    private final Long photographerId = 100L;
    private final UUID publicToken = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        gcpStorageProperties = new GcpStorageProperties();
        gcpStorageProperties.getSignedUrl().setDurationMinutes(60);
        gcpStorageProperties.getSignedUrl().setMaxDurationMinutes(120);

        storageProperties = new StorageProperties();
        storageProperties.setGenerateSignedUrlsForThumbnails(true);

        photoService = new PhotoServiceImpl(
                assetRepository,
                eventRepository,
                eventPhotographerRepository,
                faceEmbeddingRepository,
                storageService,
                gcpStorageProperties,
                storageProperties
        );
    }

    @Test
    @DisplayName("getPhotosByEvent returns mapped DTOs with signed URLs for authorized photographer")
    void testGetPhotosByEvent_Success() {
        EventDetails event = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(10L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo.jpg")
                .thumbnailUrl("events/1/thumbnail/thumb.jpg")
                .status("COMPLETED")
                .build();
        when(assetRepository.findByEventId(eventId)).thenReturn(List.of(asset));

        when(storageService.generateSignedUrl(eq("events/1/thumbnail/thumb.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/thumb-signed");
        when(storageService.generateSignedUrl(eq("events/1/original/photo.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/photo-signed");

        List<UploadResponseDto> results = photoService.getPhotosByEvent(eventId, photographerId);

        assertEquals(1, results.size());
        UploadResponseDto dto = results.get(0);
        assertEquals(10L, dto.getAssetId());
        assertEquals("https://storage.googleapis.com/photo-signed", dto.getAssetUrl());
        assertEquals("https://storage.googleapis.com/thumb-signed", dto.getThumbnailUrl());
    }

    @Test
    @DisplayName("getPhotosByEvent throws AccessDeniedException when photographer does not own the event")
    void testGetPhotosByEvent_Unauthorized() {
        EventDetails event = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        Long wrongPhotographerId = 999L;
        assertThrows(AccessDeniedException.class,
                () -> photoService.getPhotosByEvent(eventId, wrongPhotographerId));
    }

    @Test
    @DisplayName("getPhotosBySubEvent returns mapped DTOs when sub-event is valid")
    void testGetPhotosBySubEvent_Success() {
        EventDetails parentEvent = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        EventDetails subEvent = EventDetails.builder().id(subEventId).parentEventId(eventId).photographerId(photographerId).isActive(true).build();

        when(eventRepository.findById(eventId)).thenReturn(Optional.of(parentEvent));
        when(eventRepository.findById(subEventId)).thenReturn(Optional.of(subEvent));

        AssetDetails asset = AssetDetails.builder()
                .id(20L)
                .eventId(eventId)
                .subEventId(subEventId)
                .assetUrl("events/1/sub/photo.jpg")
                .thumbnailUrl("events/1/sub/thumb.jpg")
                .build();
        when(assetRepository.findByEventIdAndSubEventId(eventId, subEventId)).thenReturn(List.of(asset));

        when(storageService.generateSignedUrl(eq("events/1/sub/thumb.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/sub-thumb-signed");
        when(storageService.generateSignedUrl(eq("events/1/sub/photo.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/sub-photo-signed");

        List<UploadResponseDto> results = photoService.getPhotosBySubEvent(eventId, subEventId, photographerId);

        assertEquals(1, results.size());
        assertEquals(20L, results.get(0).getAssetId());
    }

    @Test
    @DisplayName("getPhotosByPublicToken returns mapped DTOs for valid publicToken")
    void testGetPhotosByPublicToken_Success() {
        EventDetails event = EventDetails.builder().id(eventId).publicToken(publicToken).isActive(true).build();
        when(eventRepository.findByPublicTokenAndIsActive(publicToken, true)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(30L)
                .eventId(eventId)
                .assetUrl("events/1/public/photo.jpg")
                .thumbnailUrl("events/1/public/thumb.jpg")
                .build();
        when(assetRepository.findByEventId(eventId)).thenReturn(List.of(asset));

        when(storageService.generateSignedUrl(eq("events/1/public/thumb.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/guest-thumb-signed");
        when(storageService.generateSignedUrl(eq("events/1/public/photo.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/guest-photo-signed");

        List<UploadResponseDto> results = photoService.getPhotosByPublicToken(publicToken.toString());

        assertEquals(1, results.size());
        UploadResponseDto dto = results.get(0);
        assertEquals("https://storage.googleapis.com/guest-photo-signed", dto.getAssetUrl());
        assertEquals("https://storage.googleapis.com/guest-thumb-signed", dto.getThumbnailUrl());
    }

    @Test
    @DisplayName("getPhotos sets URLs to null when storage signing fails (never returns raw keys)")
    void testGetPhotos_StorageSigningFailure_SetsUrlsToNull() {
        EventDetails event = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(10L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo.jpg")
                .thumbnailUrl("events/1/thumbnail/thumb.jpg")
                .status("COMPLETED")
                .build();
        when(assetRepository.findByEventId(eventId)).thenReturn(List.of(asset));

        when(storageService.generateSignedUrl(anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("Signing service down"));

        List<UploadResponseDto> results = photoService.getPhotosByEvent(eventId, photographerId);

        assertEquals(1, results.size());
        UploadResponseDto dto = results.get(0);
        assertNull(dto.getAssetUrl());
        assertNull(dto.getThumbnailUrl());
    }

    @Test
    @DisplayName("getPhotoUrlByPublicToken returns only requested signed URL for authorized public guest")
    void testGetPhotoUrlByPublicToken_Success() {
        EventDetails event = EventDetails.builder().id(eventId).publicToken(publicToken).isActive(true).build();
        when(eventRepository.findByPublicTokenAndIsActive(publicToken, true)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(50L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo50.jpg")
                .thumbnailUrl("events/1/thumbnail/thumb50.jpg")
                .isDeleted(false)
                .build();
        when(assetRepository.findByIdAndEventId(50L, eventId)).thenReturn(Optional.of(asset));

        when(storageService.generateSignedUrl(eq("events/1/thumbnail/thumb50.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/thumb50-fresh");

        PhotoUrlResponseDto response = photoService.getPhotoUrlByPublicToken(publicToken.toString(), 50L, "thumbnail");

        assertNotNull(response);
        assertEquals(50L, response.getAssetId());
        assertEquals("thumbnail", response.getType());
        assertEquals("https://storage.googleapis.com/thumb50-fresh", response.getUrl());

        // Verify only thumbnail was signed, NOT original
        verify(storageService, times(1)).generateSignedUrl(eq("events/1/thumbnail/thumb50.jpg"), any(Duration.class));
        verify(storageService, never()).generateSignedUrl(eq("events/1/original/photo50.jpg"), any(Duration.class));
    }

    @Test
    @DisplayName("getPhotoUrlByPublicToken throws ResourceNotFoundException for inactive or invalid token")
    void testGetPhotoUrlByPublicToken_InvalidToken_ThrowsResourceNotFoundException() {
        UUID randomToken = UUID.randomUUID();
        when(eventRepository.findByPublicTokenAndIsActive(randomToken, true)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> photoService.getPhotoUrlByPublicToken(randomToken.toString(), 50L, "thumbnail"));
    }

    @Test
    @DisplayName("getPhotoUrlByPublicToken throws IllegalArgumentException for malformed publicToken string")
    void testGetPhotoUrlByPublicToken_MalformedToken_ThrowsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class,
                () -> photoService.getPhotoUrlByPublicToken("not-a-valid-uuid", 50L, "thumbnail"));
    }

    @Test
    @DisplayName("getPhotoUrlByPublicToken rejects invalid type strictly")
    void testGetPhotoUrlByPublicToken_InvalidType_ThrowsIllegalArgumentException() {
        EventDetails event = EventDetails.builder().id(eventId).publicToken(publicToken).isActive(true).build();
        when(eventRepository.findByPublicTokenAndIsActive(publicToken, true)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(50L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo50.jpg")
                .isDeleted(false)
                .build();
        when(assetRepository.findByIdAndEventId(50L, eventId)).thenReturn(Optional.of(asset));

        assertThrows(IllegalArgumentException.class,
                () -> photoService.getPhotoUrlByPublicToken(publicToken.toString(), 50L, "malicious_type"));
    }

    @Test
    @DisplayName("getPhotoUrlByPublicToken rejects soft-deleted assets")
    void testGetPhotoUrlByPublicToken_SoftDeletedAsset_ThrowsResourceNotFoundException() {
        EventDetails event = EventDetails.builder().id(eventId).publicToken(publicToken).isActive(true).build();
        when(eventRepository.findByPublicTokenAndIsActive(publicToken, true)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(50L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo50.jpg")
                .isDeleted(true)
                .build();
        when(assetRepository.findByIdAndEventId(50L, eventId)).thenReturn(Optional.of(asset));

        assertThrows(ResourceNotFoundException.class,
                () -> photoService.getPhotoUrlByPublicToken(publicToken.toString(), 50L, "thumbnail"));
    }

    @Test
    @DisplayName("getPhotoUrlByPhotographer returns fresh signed URL for authorized photographer")
    void testGetPhotoUrlByPhotographer_Success() {
        EventDetails event = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(60L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo60.jpg")
                .thumbnailUrl("events/1/thumbnail/thumb60.jpg")
                .isDeleted(false)
                .build();
        when(assetRepository.findByIdAndEventId(60L, eventId)).thenReturn(Optional.of(asset));

        when(storageService.generateSignedUrl(eq("events/1/thumbnail/thumb60.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/thumb60-fresh");

        PhotoUrlResponseDto response = photoService.getPhotoUrlByPhotographer(eventId, 60L, photographerId, "thumbnail");

        assertNotNull(response);
        assertEquals(60L, response.getAssetId());
        assertEquals("https://storage.googleapis.com/thumb60-fresh", response.getUrl());
        assertEquals("thumbnail", response.getType());
    }

    @Test
    @DisplayName("getPhotoUrlByPhotographer throws AccessDeniedException for unauthorized photographer")
    void testGetPhotoUrlByPhotographer_Unauthorized_ThrowsAccessDeniedException() {
        Long differentPhotographerId = 999L;
        EventDetails event = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> photoService.getPhotoUrlByPhotographer(eventId, 60L, differentPhotographerId, "thumbnail"));

        assertTrue(ex.getMessage().contains("Access denied"));
    }

    @Test
    @DisplayName("getPhotoUrl throws StorageSigningException when storageService fails")
    void testGetPhotoUrl_SigningFailure_ThrowsStorageSigningException() {
        EventDetails event = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(60L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo60.jpg")
                .thumbnailUrl("events/1/thumbnail/thumb60.jpg")
                .isDeleted(false)
                .build();
        when(assetRepository.findByIdAndEventId(60L, eventId)).thenReturn(Optional.of(asset));

        when(storageService.generateSignedUrl(eq("events/1/thumbnail/thumb60.jpg"), any(Duration.class)))
                .thenThrow(new RuntimeException("GCP IAM signBlob unreachable"));

        assertThrows(StorageSigningException.class,
                () -> photoService.getPhotoUrlByPhotographer(eventId, 60L, photographerId, "thumbnail"));
    }

    @Test
    @DisplayName("getOriginalPhotoUrlByPublicToken validates token and returns signed URL for original image")
    void testGetOriginalPhotoUrlByPublicToken_Success() {
        EventDetails event = EventDetails.builder()
                .id(eventId)
                .publicToken(publicToken)
                .isActive(true)
                .build();
        when(eventRepository.findByPublicTokenAndIsActive(publicToken, true)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(15L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo.jpg")
                .isDeleted(false)
                .build();
        when(assetRepository.findByIdAndEventId(15L, eventId)).thenReturn(Optional.of(asset));

        when(storageService.generateSignedUrl(eq("events/1/original/photo.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/grabpic-media/events/1/original/photo.jpg?signed=true");

        String url = photoService.getOriginalPhotoUrlByPublicToken(publicToken.toString(), 15L);

        assertNotNull(url);
        assertTrue(url.contains("signed=true"));
    }

    @Test
    @DisplayName("deletePhoto deletes original and thumbnail from GCS and database")
    void testDeletePhoto_DeletesFromStorageAndDb() {
        EventDetails event = EventDetails.builder().id(eventId).photographerId(photographerId).isActive(true).build();
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        AssetDetails asset = AssetDetails.builder()
                .id(25L)
                .eventId(eventId)
                .assetUrl("events/1/original/photo.jpg")
                .thumbnailUrl("events/1/thumbnail/thumb.jpg")
                .build();
        when(assetRepository.findByIdAndEventId(25L, eventId)).thenReturn(Optional.of(asset));

        photoService.deletePhoto(eventId, 25L, photographerId);

        verify(faceEmbeddingRepository, times(1)).deleteByAssetId(25L);
        verify(storageService, times(1)).delete("events/1/original/photo.jpg");
        verify(storageService, times(1)).delete("events/1/thumbnail/thumb.jpg");
        verify(assetRepository, times(1)).delete(asset);
    }
}
