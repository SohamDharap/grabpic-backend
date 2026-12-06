package com.grabpic.backend.service;

import com.grabpic.backend.config.properties.GcpStorageProperties;
import com.grabpic.backend.config.properties.StorageProperties;
import com.grabpic.backend.config.properties.UploadProperties;
import com.grabpic.backend.dto.request.CompleteUploadRequestDto;
import com.grabpic.backend.dto.request.PresignUploadRequestDto;
import com.grabpic.backend.dto.request.PresignUploadRequestDto.FileMetadata;
import com.grabpic.backend.dto.response.BulkUploadResponseDto;
import com.grabpic.backend.dto.response.EmbeddingResponseDto;
import com.grabpic.backend.dto.response.FaceEmbeddingDto;
import com.grabpic.backend.dto.response.PresignUploadResponseDto;
import com.grabpic.backend.dto.response.UploadResponseDto;
import com.grabpic.backend.entity.AssetDetails;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.repository.AssetRepository;
import com.grabpic.backend.repository.EventPhotographerRepository;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.repository.FaceEmbeddingRepository;
import com.grabpic.backend.service.StorageService.StorageObjectInfo;
import com.grabpic.backend.service.impl.AsyncFaceProcessingServiceImpl;
import com.grabpic.backend.service.impl.UploadServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UploadServiceTest {

    @Mock
    private EventRepository eventRepository;

    @Mock
    private EventPhotographerRepository eventPhotographerRepository;

    @Mock
    private AssetRepository assetRepository;

    @Mock
    private FaceEmbeddingRepository faceEmbeddingRepository;

    @Mock
    private FaceEmbeddingService faceEmbeddingService;

    @Mock
    private AsyncFaceProcessingService asyncFaceProcessingService;

    @Mock
    private StorageService storageService;

    @Mock
    private ThumbnailService thumbnailService;

    private GcpStorageProperties gcpStorageProperties;
    private UploadProperties uploadProperties;
    private StorageProperties storageProperties;

    private UploadServiceImpl uploadService;
    private AsyncFaceProcessingServiceImpl asyncFaceProcessingServiceReal;

    private EventDetails testEvent;
    private final Long eventId = 1L;
    private final Long photographerId = 100L;

    @BeforeEach
    void setUp() {
        gcpStorageProperties = new GcpStorageProperties();
        gcpStorageProperties.setBucket("test-bucket");
        gcpStorageProperties.setObjectPrefix("events");
        gcpStorageProperties.setOriginalDirectory("original");
        gcpStorageProperties.setThumbnailDirectory("thumbnail");

        uploadProperties = new UploadProperties();
        uploadProperties.setMaxFiles(50);
        uploadProperties.setMaxZipSizeMb(500);
        uploadProperties.setMaxImageSizeMb(25);

        storageProperties = new StorageProperties();
        storageProperties.setUseSignedUrlsForUploadResponses(false);
        storageProperties.setDeleteOnUploadFailure(true);

        uploadService = new UploadServiceImpl(
                eventRepository,
                eventPhotographerRepository,
                assetRepository,
                asyncFaceProcessingService,
                storageService,
                gcpStorageProperties,
                uploadProperties,
                storageProperties
        );

        asyncFaceProcessingServiceReal = new AsyncFaceProcessingServiceImpl(
                assetRepository,
                faceEmbeddingRepository,
                faceEmbeddingService,
                storageService,
                thumbnailService,
                gcpStorageProperties
        );

        testEvent = EventDetails.builder()
                .id(eventId)
                .photographerId(photographerId)
                .isActive(true)
                .build();
    }

    @Test
    @DisplayName("presignUploads creates PENDING_UPLOAD asset and returns signed PUT URL")
    void testPresignUploads_Success() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(testEvent));
        when(assetRepository.findFirstByEventIdAndContentHashAndIsDeleted(eq(eventId), eq("abc123def456"), eq(false)))
                .thenReturn(Optional.empty());
        when(storageService.generateSignedUploadUrl(anyString(), eq("image/jpeg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/test-bucket/events/1/original/photo.jpg?X-Goog-Signature=put");

        when(assetRepository.save(any(AssetDetails.class))).thenAnswer(invocation -> {
            AssetDetails arg = invocation.getArgument(0);
            arg.setId(501L);
            return arg;
        });

        PresignUploadRequestDto request = PresignUploadRequestDto.builder()
                .files(List.of(FileMetadata.builder()
                        .filename("photo.jpg")
                        .contentType("image/jpeg")
                        .size(1024L)
                        .contentHash("abc123def456")
                        .build()))
                .build();

        PresignUploadResponseDto response = uploadService.presignUploads(eventId, request, photographerId);

        assertEquals(1, response.getTotalRequested());
        assertEquals(1, response.getReadyCount());
        assertEquals(0, response.getDuplicateCount());
        assertEquals(0, response.getRejectedCount());

        PresignUploadResponseDto.PresignedUploadItemDto item = response.getItems().get(0);
        assertEquals(501L, item.getAssetId());
        assertEquals("PENDING_UPLOAD", item.getStatus());
        assertFalse(item.isDuplicate());
        assertTrue(item.getUploadUrl().contains("X-Goog-Signature=put"));
        assertTrue(item.getObjectKey().startsWith("events/1/original/"));
    }

    @Test
    @DisplayName("presignUploads detects duplicate contentHash and skips PUT URL generation")
    void testPresignUploads_DuplicateHash() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(testEvent));

        AssetDetails existingAsset = AssetDetails.builder()
                .id(99L)
                .eventId(eventId)
                .photographerId(photographerId)
                .assetUrl("events/1/original/existing.jpg")
                .contentType("image/jpeg")
                .status("COMPLETED")
                .build();

        when(assetRepository.findFirstByEventIdAndContentHashAndIsDeleted(eq(eventId), eq("dup-hash"), eq(false)))
                .thenReturn(Optional.of(existingAsset));

        PresignUploadRequestDto request = PresignUploadRequestDto.builder()
                .files(List.of(FileMetadata.builder()
                        .filename("photo.jpg")
                        .contentType("image/jpeg")
                        .size(1024L)
                        .contentHash("dup-hash")
                        .build()))
                .build();

        PresignUploadResponseDto response = uploadService.presignUploads(eventId, request, photographerId);

        assertEquals(1, response.getDuplicateCount());
        assertEquals(0, response.getReadyCount());
        assertTrue(response.getItems().get(0).isDuplicate());
        assertNull(response.getItems().get(0).getUploadUrl());
        verify(storageService, never()).generateSignedUploadUrl(anyString(), anyString(), any());
        verify(assetRepository, never()).save(any());
    }

    @Test
    @DisplayName("presignUploads throws AccessDeniedException if photographer does not own event")
    void testPresignUploads_Unauthorized() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(testEvent));

        PresignUploadRequestDto request = PresignUploadRequestDto.builder()
                .files(List.of(FileMetadata.builder()
                        .filename("photo.jpg")
                        .contentType("image/jpeg")
                        .size(1024L)
                        .build()))
                .build();

        assertThrows(AccessDeniedException.class, () ->
                uploadService.presignUploads(eventId, request, 999L));
    }

    @Test
    @DisplayName("completeUploads verifies GCS object exists, updates status UPLOADED, and triggers async processing")
    void testCompleteUploads_Success() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(testEvent));

        AssetDetails pendingAsset = AssetDetails.builder()
                .id(501L)
                .eventId(eventId)
                .photographerId(photographerId)
                .originalFilename("photo.jpg")
                .assetUrl("events/1/original/photo.jpg")
                .contentType("image/jpeg")
                .status("PENDING_UPLOAD")
                .isDeleted(false)
                .build();

        when(assetRepository.findByIdAndEventId(501L, eventId)).thenReturn(Optional.of(pendingAsset));
        when(storageService.getObjectInfo("events/1/original/photo.jpg"))
                .thenReturn(Optional.of(new StorageObjectInfo(2048L, "image/jpeg")));
        when(assetRepository.save(any(AssetDetails.class))).thenAnswer(inv -> inv.getArgument(0));

        BulkUploadResponseDto response = uploadService.completeUploads(
                eventId, CompleteUploadRequestDto.builder().assetIds(List.of(501L)).build(), photographerId);

        assertEquals(1, response.getTotalFiles());
        assertEquals(1, response.getSuccessCount());
        assertEquals(0, response.getFailureCount());

        UploadResponseDto result = response.getResults().get(0);
        assertEquals("UPLOADED", result.getStatus());
        assertEquals(2048L, result.getSize());

        verify(asyncFaceProcessingService, times(1))
                .processAssetFaceEmbeddings(501L, "events/1/original/photo.jpg");
    }

    @Test
    @DisplayName("completeUploads marks asset FAILED when object is missing in GCS")
    void testCompleteUploads_MissingGcsObject() {
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(testEvent));

        AssetDetails pendingAsset = AssetDetails.builder()
                .id(502L)
                .eventId(eventId)
                .photographerId(photographerId)
                .originalFilename("missing.jpg")
                .assetUrl("events/1/original/missing.jpg")
                .status("PENDING_UPLOAD")
                .isDeleted(false)
                .build();

        when(assetRepository.findByIdAndEventId(502L, eventId)).thenReturn(Optional.of(pendingAsset));
        when(storageService.getObjectInfo("events/1/original/missing.jpg")).thenReturn(Optional.empty());
        when(assetRepository.save(any(AssetDetails.class))).thenAnswer(inv -> inv.getArgument(0));

        BulkUploadResponseDto response = uploadService.completeUploads(
                eventId, CompleteUploadRequestDto.builder().assetIds(List.of(502L)).build(), photographerId);

        assertEquals(1, response.getTotalFiles());
        assertEquals(0, response.getSuccessCount());
        assertEquals(1, response.getFailureCount());
        assertEquals("FAILED", pendingAsset.getStatus());
        verify(asyncFaceProcessingService, never()).processAssetFaceEmbeddings(anyLong(), anyString());
    }

    @Test
    @DisplayName("Async processing downloads from GCS, generates & uploads thumbnail, and marks COMPLETED")
    void testAsyncFaceProcessing_GeneratesThumbnailAndEmbeddings() throws Exception {
        String objectKey = "events/1/original/test.jpg";
        when(storageService.download(objectKey)).thenReturn("sample-image-bytes".getBytes());
        when(thumbnailService.generateThumbnail(any(byte[].class), eq("image/jpeg")))
                .thenReturn("thumb-bytes".getBytes());
        when(storageService.upload(anyString(), any(byte[].class), eq("image/jpeg")))
                .thenAnswer(inv -> inv.getArgument(0));

        AssetDetails asset = AssetDetails.builder()
                .id(10L)
                .eventId(eventId)
                .originalFilename("test.jpg")
                .contentType("image/jpeg")
                .assetUrl(objectKey)
                .thumbnailUrl(null)
                .status("UPLOADED")
                .build();

        when(assetRepository.findById(10L)).thenReturn(Optional.of(asset));

        FaceEmbeddingDto faceDto = FaceEmbeddingDto.builder()
                .embedding(List.of(0.1, 0.2, 0.3))
                .build();
        EmbeddingResponseDto responseDto = EmbeddingResponseDto.builder()
                .faces(List.of(faceDto))
                .build();

        when(faceEmbeddingService.getAllFaces(any(MultipartFile.class))).thenReturn(responseDto);

        asyncFaceProcessingServiceReal.processAssetFaceEmbeddings(10L, objectKey);

        ArgumentCaptor<AssetDetails> assetCaptor = ArgumentCaptor.forClass(AssetDetails.class);
        verify(assetRepository, atLeastOnce()).save(assetCaptor.capture());

        AssetDetails finalAsset = assetCaptor.getValue();
        assertEquals("COMPLETED", finalAsset.getStatus());
        assertNotNull(finalAsset.getThumbnailUrl());
        assertTrue(finalAsset.getThumbnailUrl().startsWith("events/1/thumbnail/"));
        assertNull(finalAsset.getFailureReason());

        verify(storageService, times(1)).upload(startsWith("events/1/thumbnail/"), any(byte[].class), eq("image/jpeg"));
        verify(faceEmbeddingRepository, times(1)).insertFaceEmbedding(eq(10L), anyString());
        verify(storageService, times(1)).download(objectKey);
    }

    @Test
    @DisplayName("Async processing completes non-face photos (venue/decorations) with COMPLETED status and 0 embeddings")
    void testAsyncFaceProcessing_VenuePhotoWithoutFace() throws Exception {
        String objectKey = "events/1/original/stage_decorations.jpg";
        when(storageService.download(objectKey)).thenReturn("venue-stage-bytes".getBytes());
        when(thumbnailService.generateThumbnail(any(byte[].class), anyString())).thenReturn(null);

        AssetDetails asset = AssetDetails.builder()
                .id(20L)
                .eventId(eventId)
                .originalFilename("stage_decorations.jpg")
                .assetUrl(objectKey)
                .status("UPLOADED")
                .build();

        when(assetRepository.findById(20L)).thenReturn(Optional.of(asset));

        EmbeddingResponseDto emptyResponse = EmbeddingResponseDto.builder()
                .faces(List.of())
                .build();
        when(faceEmbeddingService.getAllFaces(any(MultipartFile.class))).thenReturn(emptyResponse);

        asyncFaceProcessingServiceReal.processAssetFaceEmbeddings(20L, objectKey);

        ArgumentCaptor<AssetDetails> assetCaptor = ArgumentCaptor.forClass(AssetDetails.class);
        verify(assetRepository, atLeastOnce()).save(assetCaptor.capture());

        AssetDetails finalAsset = assetCaptor.getValue();
        assertEquals("COMPLETED", finalAsset.getStatus());
        assertEquals(objectKey, finalAsset.getThumbnailUrl());
        assertNull(finalAsset.getFailureReason());

        verify(faceEmbeddingRepository, never()).insertFaceEmbedding(anyLong(), anyString());
    }
}
