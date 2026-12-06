package com.grabpic.backend.service.impl;

import com.grabpic.backend.config.properties.GcpStorageProperties;
import com.grabpic.backend.config.properties.StorageProperties;
import com.grabpic.backend.converter.VectorConverter;
import com.grabpic.backend.dto.response.SearchResultDto;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.exception.FaceEmbeddingException;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.repository.FaceEmbeddingRepository;
import com.grabpic.backend.security.JwtUtil;
import com.grabpic.backend.service.FaceEmbeddingService;
import com.grabpic.backend.service.SearchService;
import com.grabpic.backend.service.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class SearchServiceImpl implements SearchService {

    private static final double MAX_COSINE_DISTANCE = 0.75;

    private final EventRepository eventRepository;
    private final FaceEmbeddingRepository faceEmbeddingRepository;
    private final FaceEmbeddingService faceEmbeddingService;
    private final StorageService storageService;
    private final GcpStorageProperties gcpStorageProperties;
    private final StorageProperties storageProperties;
    private final JwtUtil jwtUtil;

    @Override
    public List<SearchResultDto> searchByFace(String publicToken, MultipartFile selfieFile) {
        return searchByFacePaginated(publicToken, selfieFile, null, null).results();
    }

    @Override
    public SearchPageResult searchByFacePaginated(String publicToken, MultipartFile selfieFile, Integer page, Integer size) {
        try {
            // Validate event exists
            UUID tokenUuid = UUID.fromString(publicToken);
            EventDetails event = eventRepository.findByPublicTokenAndIsActive(tokenUuid, true)
                    .orElseThrow(() -> new RuntimeException("Event not found or inactive"));

            // Extract face embedding from selfie
            List<Double> queryEmbedding = faceEmbeddingService.getEmbedding(selfieFile);

            // Convert embedding to vector string format for pgvector
            float[] queryEmbeddingArray = convertDoubleListToFloatArray(queryEmbedding);
            String queryVectorString = VectorConverter.convertFloatArrayToVectorString(queryEmbeddingArray);

            log.info("Executing unlimited pgvector cosine distance search for eventId: {}", event.getId());
            List<Object[]> allMatches = faceEmbeddingRepository.findAllMatchingEmbeddings(
                    event.getId(), queryVectorString, MAX_COSINE_DISTANCE);

            // Filter defensively in case a mock or DB query returns items above threshold
            List<Object[]> validMatches = new ArrayList<>();
            for (Object[] row : allMatches) {
                double distance = ((Number) row[3]).doubleValue();
                if (distance <= MAX_COSINE_DISTANCE) {
                    validMatches.add(row);
                }
            }

            long totalCount = validMatches.size();
            int safePage = (page != null && page >= 0) ? page : 0;
            int safeSize = (size != null && size > 0) ? size : (int) totalCount;

            List<Object[]> pageSlice;
            boolean hasMore = false;
            if (size != null && size > 0) {
                int fromIndex = Math.min(safePage * safeSize, validMatches.size());
                int toIndex = Math.min(fromIndex + safeSize, validMatches.size());
                pageSlice = validMatches.subList(fromIndex, toIndex);
                hasMore = toIndex < validMatches.size();
            } else {
                pageSlice = validMatches;
            }

            Duration signedUrlDuration = Duration.ofMinutes(gcpStorageProperties.getSignedUrl().getDurationMinutes());

            // Sign GCS URLs only for the requested page slice
            List<SearchResultDto> searchResults = new ArrayList<>(pageSlice.size());
            for (Object[] result : pageSlice) {
                Long assetId = ((Number) result[0]).longValue();
                String assetKey = (String) result[1];
                String thumbnailKey = (String) result[2];
                double distance = ((Number) result[3]).doubleValue();

                double similarity = Math.max(0.0, 1.0 - distance);
                log.debug("Matched assetId: {}, distance: {}, similarity: {}", assetId, distance, similarity);

                String signedThumbnailUrl = null;
                if (storageProperties.isGenerateSignedUrlsForThumbnails() && thumbnailKey != null) {
                    try {
                        signedThumbnailUrl = storageService.generateSignedUrl(thumbnailKey, signedUrlDuration);
                    } catch (Exception e) {
                        log.error("Failed to sign thumbnail URL for key '{}' (assetId={}): {}", thumbnailKey, assetId, e.getMessage());
                    }
                }

                String signedAssetUrl = null;
                if (assetKey != null) {
                    try {
                        signedAssetUrl = storageService.generateSignedUrl(assetKey, signedUrlDuration);
                    } catch (Exception e) {
                        log.error("Failed to sign asset URL for key '{}' (assetId={}): {}", assetKey, assetId, e.getMessage());
                    }
                }

                String accessToken = jwtUtil.generatePublicAssetAccessToken(publicToken, assetId);
                searchResults.add(new SearchResultDto(assetId, signedAssetUrl, signedThumbnailUrl, similarity, accessToken));
            }

            log.info("Found {} total matching photos for event {} (returning {} for page={}, size={})",
                    totalCount, event.getId(), searchResults.size(), safePage, safeSize);

            return new SearchPageResult(searchResults, totalCount, hasMore, safePage, safeSize);

        } catch (FaceEmbeddingException.NoFaceDetectedException e) {
            log.warn("No face detected in selfie image");
            throw new IllegalArgumentException("No face detected in the selfie. Please upload an image with a clearly visible face.");
        } catch (FaceEmbeddingException.MultipleFacesDetectedException e) {
            log.warn("Multiple faces detected in selfie image: {}", e.getMessage());
            throw new IllegalArgumentException("Multiple faces detected in your selfie. Please upload or capture a photo with only one face.");
        } catch (FaceEmbeddingException.ServiceUnavailableException e) {
            log.error("Face embedding service unavailable during search: {}", e.getMessage());
            throw new RuntimeException("Face detection service is temporarily unavailable. Please try again later.");
        } catch (FaceEmbeddingException e) {
            log.error("Error processing face embedding for search: {}", e.getMessage());
            throw new RuntimeException("Failed to process face embedding: " + e.getMessage());
        } catch (Exception e) {
            log.error("Error searching by face: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to search by face: " + e.getMessage());
        }
    }

    private float[] convertDoubleListToFloatArray(List<Double> embedding) {
        float[] result = new float[embedding.size()];
        for (int i = 0; i < embedding.size(); i++) {
            result[i] = embedding.get(i).floatValue();
        }
        return result;
    }
}
