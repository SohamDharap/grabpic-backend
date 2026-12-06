package com.grabpic.backend.service;

import com.grabpic.backend.config.properties.GcpStorageProperties;
import com.grabpic.backend.config.properties.StorageProperties;
import com.grabpic.backend.dto.response.SearchResultDto;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.exception.FaceEmbeddingException;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.repository.FaceEmbeddingRepository;
import com.grabpic.backend.security.JwtUtil;
import com.grabpic.backend.service.impl.SearchServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SearchServiceTest {

    @Mock
    private EventRepository eventRepository;

    @Mock
    private FaceEmbeddingRepository faceEmbeddingRepository;

    @Mock
    private FaceEmbeddingService faceEmbeddingService;

    @Mock
    private StorageService storageService;

    @Mock
    private JwtUtil jwtUtil;

    private GcpStorageProperties gcpStorageProperties;
    private StorageProperties storageProperties;
    private SearchServiceImpl searchService;

    private final UUID publicToken = UUID.randomUUID();
    private EventDetails event;

    @BeforeEach
    void setUp() {
        gcpStorageProperties = new GcpStorageProperties();
        gcpStorageProperties.getSignedUrl().setEnabled(true);
        gcpStorageProperties.getSignedUrl().setDurationMinutes(15);

        storageProperties = new StorageProperties();
        storageProperties.setGenerateSignedUrlsForThumbnails(true);

        searchService = new SearchServiceImpl(
                eventRepository,
                faceEmbeddingRepository,
                faceEmbeddingService,
                storageService,
                gcpStorageProperties,
                storageProperties,
                jwtUtil
        );

        lenient().when(jwtUtil.generatePublicAssetAccessToken(anyString(), anyLong()))
                .thenReturn("mock-public-asset-token");

        event = new EventDetails();
        event.setId(1L);
        event.setPublicToken(publicToken);
        event.setIsActive(true);
    }

    @Test
    @DisplayName("searchByFace should return both assetUrl and thumbnailUrl signed URLs")
    void testSearchByFace_Success_ReturnsAssetUrlAndThumbnailUrl() {
        when(eventRepository.findByPublicTokenAndIsActive(eq(publicToken), eq(true)))
                .thenReturn(Optional.of(event));

        MockMultipartFile selfie = new MockMultipartFile(
                "selfie", "selfie.jpg", "image/jpeg", new byte[]{1, 2, 3});

        List<Double> embedding = new ArrayList<>();
        for (int i = 0; i < 512; i++) {
            embedding.add(0.05);
        }
        when(faceEmbeddingService.getEmbedding(any())).thenReturn(embedding);

        List<Object[]> dbResults = new ArrayList<>();
        dbResults.add(new Object[]{10L, "events/1/original/photo1.jpg", "events/1/thumbnail/thumb1.jpg", 0.20});
        dbResults.add(new Object[]{20L, "events/1/original/photo2.jpg", "events/1/thumbnail/thumb2.jpg", 0.90}); // > 0.75 distance, excluded

        when(faceEmbeddingRepository.findAllMatchingEmbeddings(eq(1L), anyString(), eq(0.75)))
                .thenReturn(dbResults);

        when(storageService.generateSignedUrl(eq("events/1/thumbnail/thumb1.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/thumb1-signed");
        when(storageService.generateSignedUrl(eq("events/1/original/photo1.jpg"), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/photo1-signed");

        List<SearchResultDto> results = searchService.searchByFace(publicToken.toString(), selfie);

        assertNotNull(results);
        assertEquals(1, results.size());

        SearchResultDto match = results.get(0);
        assertEquals(10L, match.getAssetId());
        assertEquals("https://storage.googleapis.com/photo1-signed", match.getAssetUrl());
        assertEquals("https://storage.googleapis.com/thumb1-signed", match.getThumbnailUrl());
        assertEquals(0.80, match.getSimilarityScore(), 0.001);

        verify(storageService).generateSignedUrl(eq("events/1/original/photo1.jpg"), any(Duration.class));
        verify(storageService).generateSignedUrl(eq("events/1/thumbnail/thumb1.jpg"), any(Duration.class));
    }

    @Test
    @DisplayName("searchByFace sets URLs to null when storage signing fails (never returns raw keys)")
    void testSearchByFace_StorageSigningFailure_SetsUrlsToNull() {
        when(eventRepository.findByPublicTokenAndIsActive(eq(publicToken), eq(true)))
                .thenReturn(Optional.of(event));

        MockMultipartFile selfie = new MockMultipartFile(
                "selfie", "selfie.jpg", "image/jpeg", new byte[]{1, 2, 3});

        List<Double> embedding = List.of(0.1, 0.2);
        when(faceEmbeddingService.getEmbedding(any())).thenReturn(embedding);

        List<Object[]> dbResults = new ArrayList<>();
        dbResults.add(new Object[]{10L, "events/1/original/photo1.jpg", "events/1/thumbnail/thumb1.jpg", 0.10});
        when(faceEmbeddingRepository.findAllMatchingEmbeddings(eq(1L), anyString(), eq(0.75)))
                .thenReturn(dbResults);

        when(storageService.generateSignedUrl(anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("GCS sign error"));

        List<SearchResultDto> results = searchService.searchByFace(publicToken.toString(), selfie);

        assertEquals(1, results.size());
        SearchResultDto match = results.get(0);
        assertEquals(10L, match.getAssetId());
        assertNull(match.getAssetUrl());
        assertNull(match.getThumbnailUrl());
    }

    @Test
    @DisplayName("searchByFace throws friendly exception when no face detected")
    void testSearchByFace_NoFaceDetected() {
        when(eventRepository.findByPublicTokenAndIsActive(eq(publicToken), eq(true)))
                .thenReturn(Optional.of(event));

        MockMultipartFile selfie = new MockMultipartFile(
                "selfie", "selfie.jpg", "image/jpeg", new byte[]{1, 2, 3});

        when(faceEmbeddingService.getEmbedding(any()))
                .thenThrow(new FaceEmbeddingException.NoFaceDetectedException("No face found"));

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> searchService.searchByFace(publicToken.toString(), selfie));

        assertTrue(ex.getMessage().contains("No face detected in the selfie"));
    }

    @Test
    @DisplayName("searchByFace rejects selfie containing multiple faces")
    void testSearchByFace_MultipleFacesDetected() {
        when(eventRepository.findByPublicTokenAndIsActive(eq(publicToken), eq(true)))
                .thenReturn(Optional.of(event));

        MockMultipartFile selfie = new MockMultipartFile(
                "selfie", "group.jpg", "image/jpeg", new byte[]{1, 2, 3});

        when(faceEmbeddingService.getEmbedding(any()))
                .thenThrow(new FaceEmbeddingException.MultipleFacesDetectedException("Multiple faces detected (2)"));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> searchService.searchByFace(publicToken.toString(), selfie));

        assertTrue(ex.getMessage().contains("only one face"));
    }

    @Test
    @DisplayName("searchByFacePaginated returns requested page slice and only signs URLs for that page")
    void testSearchByFacePaginated_SlicesAndSignsOnlyPage() {
        when(eventRepository.findByPublicTokenAndIsActive(eq(publicToken), eq(true)))
                .thenReturn(Optional.of(event));

        MockMultipartFile selfie = new MockMultipartFile(
                "selfie", "selfie.jpg", "image/jpeg", new byte[]{1, 2, 3});
        when(faceEmbeddingService.getEmbedding(any())).thenReturn(List.of(0.1, 0.2));

        List<Object[]> dbResults = new ArrayList<>();
        for (long i = 1; i <= 25; i++) {
            dbResults.add(new Object[]{i, "events/1/original/p" + i + ".jpg", "events/1/thumbnail/t" + i + ".jpg", 0.20});
        }
        when(faceEmbeddingRepository.findAllMatchingEmbeddings(eq(1L), anyString(), eq(0.75)))
                .thenReturn(dbResults);
        when(storageService.generateSignedUrl(anyString(), any(Duration.class)))
                .thenReturn("https://storage.googleapis.com/signed");

        SearchService.SearchPageResult page0 = searchService.searchByFacePaginated(publicToken.toString(), selfie, 0, 20);
        assertEquals(25L, page0.totalCount());
        assertTrue(page0.hasMore());
        assertEquals(20, page0.results().size());
        verify(storageService, times(40)).generateSignedUrl(anyString(), any(Duration.class));

        SearchService.SearchPageResult page1 = searchService.searchByFacePaginated(publicToken.toString(), selfie, 1, 20);
        assertEquals(25L, page1.totalCount());
        assertFalse(page1.hasMore());
        assertEquals(5, page1.results().size());
    }
}
