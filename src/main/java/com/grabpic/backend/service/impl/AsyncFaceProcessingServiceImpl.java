package com.grabpic.backend.service.impl;

import com.grabpic.backend.config.properties.GcpStorageProperties;
import com.grabpic.backend.converter.VectorConverter;
import com.grabpic.backend.dto.response.EmbeddingResponseDto;
import com.grabpic.backend.dto.response.FaceEmbeddingDto;
import com.grabpic.backend.entity.AssetDetails;
import com.grabpic.backend.exception.FaceEmbeddingException;
import com.grabpic.backend.repository.AssetRepository;
import com.grabpic.backend.repository.FaceEmbeddingRepository;
import com.grabpic.backend.service.AsyncFaceProcessingService;
import com.grabpic.backend.service.FaceEmbeddingService;
import com.grabpic.backend.service.StorageService;
import com.grabpic.backend.service.ThumbnailService;
import com.grabpic.backend.util.ByteArrayMultipartFile;
import com.grabpic.backend.util.ObjectKeyGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class AsyncFaceProcessingServiceImpl implements AsyncFaceProcessingService {

    private final AssetRepository assetRepository;
    private final FaceEmbeddingRepository faceEmbeddingRepository;
    private final FaceEmbeddingService faceEmbeddingService;
    private final StorageService storageService;
    private final ThumbnailService thumbnailService;
    private final GcpStorageProperties gcpStorageProperties;

    @Override
    @Async("faceProcessingExecutor")
    public void processAssetFaceEmbeddings(Long assetId, String objectKey) {
        log.info("Starting background processing for assetId={}, objectKey={}", assetId, objectKey);

        AssetDetails asset = assetRepository.findById(assetId).orElse(null);
        if (asset == null || Boolean.TRUE.equals(asset.getIsDeleted())) {
            log.warn("Asset id={} not found or deleted; skipping background processing.", assetId);
            return;
        }

        // 1. Update state to PROCESSING
        asset.setStatus("PROCESSING");
        asset.setFailureReason(null);
        assetRepository.save(asset);

        try {
            // 2. Download original image bytes from cloud storage (GCS)
            byte[] fileBytes = storageService.download(objectKey);
            if (fileBytes == null || fileBytes.length == 0) {
                throw new IllegalStateException("Storage returned empty payload for objectKey: " + objectKey);
            }

            String filename = asset.getOriginalFilename() != null ? asset.getOriginalFilename() : "image.jpg";
            String contentType = asset.getContentType() != null ? asset.getContentType() : "image/jpeg";

            // 3. Generate and upload thumbnail to GCS if not yet created
            if (asset.getThumbnailUrl() == null || asset.getThumbnailUrl().isBlank()) {
                byte[] thumbnailBytes = thumbnailService.generateThumbnail(fileBytes, contentType);
                if (thumbnailBytes != null && thumbnailBytes.length > 0) {
                    String thumbnailKey = ObjectKeyGenerator.generateThumbnailKey(
                            gcpStorageProperties, asset.getEventId(), asset.getContentHash(), filename);
                    String uploadedThumbnailKey = storageService.upload(thumbnailKey, thumbnailBytes, "image/jpeg");
                    asset.setThumbnailUrl(uploadedThumbnailKey);
                    log.debug("Generated and uploaded thumbnail for assetId={}: key='{}'", assetId, uploadedThumbnailKey);
                } else {
                    asset.setThumbnailUrl(objectKey);
                }
            }

            MultipartFile multipartFile = new ByteArrayMultipartFile(fileBytes, filename, filename, contentType);

            // 4. Call InsightFace service
            EmbeddingResponseDto responseDto = faceEmbeddingService.getAllFaces(multipartFile);

            int faceCount = 0;
            if (responseDto != null && responseDto.getFaces() != null) {
                faceCount = responseDto.getFaces().size();
                // 5. Save face embeddings into pgvector repository
                for (FaceEmbeddingDto face : responseDto.getFaces()) {
                    float[] embeddingArray = convertDoubleListToFloatArray(face.getEmbedding());
                    String vectorStr = VectorConverter.convertFloatArrayToVectorString(embeddingArray);
                    faceEmbeddingRepository.insertFaceEmbedding(asset.getId(), vectorStr);
                }
            }

            // 6. Mark status COMPLETED for all valid event photos (whether containing faces or venue/decorations)
            asset.setStatus("COMPLETED");
            asset.setFailureReason(null);
            assetRepository.save(asset);

            log.info("Successfully processed assetId={}: detected {} face(s). Status marked COMPLETED.", assetId, faceCount);

        } catch (FaceEmbeddingException.ServiceUnavailableException e) {
            log.error("Face embedding service unavailable for assetId={}: {}", assetId, e.getMessage());
            asset.setStatus("FAILED");
            asset.setFailureReason("Face detection service unavailable.");
            assetRepository.save(asset);
        } catch (Exception e) {
            log.error("Failed processing for assetId={}: {}", assetId, e.getMessage(), e);
            asset.setStatus("FAILED");
            asset.setFailureReason(e.getMessage());
            assetRepository.save(asset);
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
