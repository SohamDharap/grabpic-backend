package com.grabpic.backend.service.impl;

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
import com.grabpic.backend.service.PhotoService;
import com.grabpic.backend.service.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class PhotoServiceImpl implements PhotoService {

    private static final ExecutorService SIGNING_EXECUTOR = Executors.newFixedThreadPool(16, r -> {
        Thread t = new Thread(r, "gcs-url-signer");
        t.setDaemon(true);
        return t;
    });

    private final AssetRepository assetRepository;
    private final EventRepository eventRepository;
    private final EventPhotographerRepository eventPhotographerRepository;
    private final FaceEmbeddingRepository faceEmbeddingRepository;
    private final StorageService storageService;
    private final GcpStorageProperties gcpStorageProperties;
    private final StorageProperties storageProperties;

    @Override
    public List<UploadResponseDto> getPhotosByEvent(Long eventId, Long photographerId) {
        validateEventOwnership(eventId, photographerId);
        List<AssetDetails> assets = assetRepository.findByEventId(eventId).stream()
                .filter(asset -> !Boolean.TRUE.equals(asset.getIsDeleted()))
                .filter(asset -> !"PENDING_UPLOAD".equals(asset.getStatus()))
                .collect(Collectors.toList());
        return mapAssetsConcurrently(assets);
    }

    @Override
    public List<UploadResponseDto> getPhotosBySubEvent(Long eventId, Long subEventId, Long photographerId) {
        validateEventOwnership(eventId, photographerId);
        validateSubEventBelongsToEvent(subEventId, eventId, photographerId);
        List<AssetDetails> assets = assetRepository.findByEventIdAndSubEventId(eventId, subEventId).stream()
                .filter(asset -> !Boolean.TRUE.equals(asset.getIsDeleted()))
                .filter(asset -> !"PENDING_UPLOAD".equals(asset.getStatus()))
                .collect(Collectors.toList());
        return mapAssetsConcurrently(assets);
    }

    @Override
    public List<UploadResponseDto> getPhotosByPublicToken(String publicToken) {
        UUID tokenUuid;
        try {
            tokenUuid = UUID.fromString(publicToken);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid public token format: " + publicToken);
        }

        EventDetails event = eventRepository.findByPublicTokenAndIsActive(tokenUuid, true)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found or inactive for token: " + publicToken));

        List<AssetDetails> assets = assetRepository.findByEventId(event.getId()).stream()
                .filter(asset -> !Boolean.TRUE.equals(asset.getIsDeleted()))
                .filter(asset -> !"PENDING_UPLOAD".equals(asset.getStatus()))
                .collect(Collectors.toList());
        return mapAssetsConcurrently(assets);
    }

    @Override
    public String getOriginalPhotoUrlByPublicToken(String publicToken, Long assetId) {
        UUID tokenUuid;
        try {
            tokenUuid = UUID.fromString(publicToken);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid public token format: " + publicToken);
        }

        EventDetails event = eventRepository.findByPublicTokenAndIsActive(tokenUuid, true)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found or inactive for token: " + publicToken));

        AssetDetails asset = assetRepository.findByIdAndEventId(assetId, event.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found with id: " + assetId + " under this event"));

        if (Boolean.TRUE.equals(asset.getIsDeleted())) {
            throw new ResourceNotFoundException("Photo has been deleted: id=" + assetId);
        }

        if (asset.getAssetUrl() == null || asset.getAssetUrl().isBlank()) {
            throw new ResourceNotFoundException("Original image not found for asset id: " + assetId);
        }

        Duration duration = Duration.ofMinutes(gcpStorageProperties.getSignedUrl().getDurationMinutes());
        try {
            String signedUrl = storageService.generateSignedUrl(asset.getAssetUrl(), duration);
            if (signedUrl == null) {
                throw new StorageSigningException("Storage service returned null signed URL for assetId=" + assetId);
            }
            return signedUrl;
        } catch (StorageSigningException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to generate signed original URL for assetId={}: {}", assetId, e.getMessage());
            throw new StorageSigningException("Failed to generate signed URL for assetId=" + assetId + ": " + e.getMessage(), e);
        }
    }

    @Override
    public String getOriginalPhotoUrlByPhotographer(Long eventId, Long assetId, Long photographerId) {
        validateEventOwnership(eventId, photographerId);

        AssetDetails asset = assetRepository.findByIdAndEventId(assetId, eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found with id: " + assetId + " under event id: " + eventId));

        if (Boolean.TRUE.equals(asset.getIsDeleted())) {
            throw new ResourceNotFoundException("Photo has been deleted: id=" + assetId);
        }

        if (asset.getAssetUrl() == null || asset.getAssetUrl().isBlank()) {
            throw new ResourceNotFoundException("Original image not found for asset id: " + assetId);
        }

        Duration duration = Duration.ofMinutes(gcpStorageProperties.getSignedUrl().getDurationMinutes());
        try {
            String signedUrl = storageService.generateSignedUrl(asset.getAssetUrl(), duration);
            if (signedUrl == null) {
                throw new StorageSigningException("Storage service returned null signed URL for assetId=" + assetId);
            }
            return signedUrl;
        } catch (StorageSigningException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to generate signed original URL for assetId={}: {}", assetId, e.getMessage());
            throw new StorageSigningException("Failed to generate signed URL for assetId=" + assetId + ": " + e.getMessage(), e);
        }
    }

    @Override
    public PhotoUrlResponseDto getPhotoUrlByPublicToken(String publicToken, Long assetId, String type) {
        UUID tokenUuid;
        try {
            tokenUuid = UUID.fromString(publicToken);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid public token format: " + publicToken);
        }

        EventDetails event = eventRepository.findByPublicTokenAndIsActive(tokenUuid, true)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found or inactive for token: " + publicToken));

        AssetDetails asset = assetRepository.findByIdAndEventId(assetId, event.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found with id: " + assetId + " under this event"));

        if (Boolean.TRUE.equals(asset.getIsDeleted())) {
            throw new ResourceNotFoundException("Photo has been deleted: id=" + assetId);
        }

        return generatePhotoUrlResponse(asset, type);
    }

    @Override
    public PhotoUrlResponseDto getPhotoUrlByPhotographer(Long eventId, Long assetId, Long photographerId, String type) {
        validateEventOwnership(eventId, photographerId);

        AssetDetails asset = assetRepository.findByIdAndEventId(assetId, eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found with id: " + assetId + " under event id: " + eventId));

        if (Boolean.TRUE.equals(asset.getIsDeleted())) {
            throw new ResourceNotFoundException("Photo has been deleted: id=" + assetId);
        }

        return generatePhotoUrlResponse(asset, type);
    }

    private PhotoUrlResponseDto generatePhotoUrlResponse(AssetDetails asset, String type) {
        if ("PENDING_UPLOAD".equals(asset.getStatus())) {
            throw new ResourceNotFoundException("Photo has not been uploaded yet: id=" + asset.getId());
        }
        if (type == null || (!type.equalsIgnoreCase("original") && !type.equalsIgnoreCase("thumbnail"))) {
            throw new IllegalArgumentException("Invalid photo type: '" + type + "'. Allowed values are 'thumbnail' or 'original'");
        }

        String normalizedType = type.toLowerCase();
        Duration duration = Duration.ofMinutes(gcpStorageProperties.getSignedUrl().getDurationMinutes());

        String targetKey;
        if ("original".equals(normalizedType)) {
            targetKey = asset.getAssetUrl();
            if (targetKey == null || targetKey.isBlank()) {
                throw new ResourceNotFoundException("Original image not found for asset id: " + asset.getId());
            }
        } else {
            targetKey = (asset.getThumbnailUrl() != null && !asset.getThumbnailUrl().isBlank())
                    ? asset.getThumbnailUrl()
                    : asset.getAssetUrl();
            if (targetKey == null || targetKey.isBlank()) {
                throw new ResourceNotFoundException("Thumbnail image not found for asset id: " + asset.getId());
            }
        }

        String signedUrl;
        try {
            signedUrl = storageService.generateSignedUrl(targetKey, duration);
            if (signedUrl == null) {
                throw new StorageSigningException("Storage service returned null signed URL for assetId=" + asset.getId());
            }
        } catch (StorageSigningException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to generate signed {} URL for assetId={}: {}", normalizedType, asset.getId(), e.getMessage());
            throw new StorageSigningException("Failed to generate signed URL for assetId=" + asset.getId() + ": " + e.getMessage(), e);
        }

        return PhotoUrlResponseDto.builder()
                .assetId(asset.getId())
                .url(signedUrl)
                .type(normalizedType)
                .build();
    }

    @Override
    @Transactional
    public void deletePhoto(Long eventId, Long assetId, Long photographerId) {
        validateEventOwnership(eventId, photographerId);

        AssetDetails asset = assetRepository.findByIdAndEventId(assetId, eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found with id: " + assetId + " under event id: " + eventId));

        // 1. Delete face embeddings from DB
        faceEmbeddingRepository.deleteByAssetId(asset.getId());

        // 2. Delete original object and thumbnail object from Cloud Storage (GCS)
        deleteStorageObjectQuietly(asset.getAssetUrl());
        if (asset.getThumbnailUrl() != null && !asset.getThumbnailUrl().equals(asset.getAssetUrl())) {
            deleteStorageObjectQuietly(asset.getThumbnailUrl());
        }

        // 3. Hard delete asset record from DB
        assetRepository.delete(asset);
        log.info("Deleted photo asset id={} from event id={}", assetId, eventId);
    }

    // ── Private Helpers ───────────────────────────────────────────────────────

    private EventDetails validateEventOwnership(Long eventId, Long photographerId) {
        EventDetails event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));
        boolean isOwner = event.getPhotographerId().equals(photographerId);
        boolean isAssigned = !isOwner && eventPhotographerRepository.existsByEventIdAndPhotographerId(eventId, photographerId);
        if (!isOwner && !isAssigned) {
            throw new AccessDeniedException("Access denied: event does not belong to this photographer");
        }
        return event;
    }

    private void validateSubEventBelongsToEvent(Long subEventId, Long eventId, Long photographerId) {
        EventDetails subEvent = eventRepository.findById(subEventId)
                .orElseThrow(() -> new ResourceNotFoundException("Sub-event not found with id: " + subEventId));
        if (!eventId.equals(subEvent.getParentEventId())) {
            throw new IllegalArgumentException("Sub-event id=" + subEventId + " does not belong to event id=" + eventId);
        }
    }

    private List<UploadResponseDto> mapAssetsConcurrently(List<AssetDetails> assets) {
        if (assets.size() <= 1) {
            return assets.stream().map(this::mapToUploadResponseDto).collect(Collectors.toList());
        }
        List<CompletableFuture<UploadResponseDto>> futures = assets.stream()
                .map(asset -> CompletableFuture.supplyAsync(() -> mapToUploadResponseDto(asset), SIGNING_EXECUTOR))
                .collect(Collectors.toList());
        return futures.stream()
                .map(CompletableFuture::join)
                .collect(Collectors.toList());
    }

    private UploadResponseDto mapToUploadResponseDto(AssetDetails asset) {
        Duration duration = Duration.ofMinutes(gcpStorageProperties.getSignedUrl().getDurationMinutes());

        String displayThumbnailUrl = null;
        if (storageProperties.isGenerateSignedUrlsForThumbnails() && asset.getThumbnailUrl() != null) {
            try {
                displayThumbnailUrl = storageService.generateSignedUrl(asset.getThumbnailUrl(), duration);
            } catch (Exception e) {
                log.error("Failed to generate signed URL for thumbnail (assetId={}, key='{}'): {}",
                        asset.getId(), asset.getThumbnailUrl(), e.getMessage());
                displayThumbnailUrl = null;
            }
        }

        String displayAssetUrl = null;
        boolean shouldSignOriginal = !storageProperties.isGenerateOriginalSignedUrlOnDemand()
                || displayThumbnailUrl == null;
        if (shouldSignOriginal && asset.getAssetUrl() != null) {
            try {
                displayAssetUrl = storageService.generateSignedUrl(asset.getAssetUrl(), duration);
            } catch (Exception e) {
                log.error("Failed to generate signed URL for asset (assetId={}, key='{}'): {}",
                        asset.getId(), asset.getAssetUrl(), e.getMessage());
                displayAssetUrl = null;
            }
        }

        UploadResponseDto dto = UploadResponseDto.success(
                asset.getId(),
                displayAssetUrl,
                displayThumbnailUrl,
                asset.getSize(),
                asset.getEventId(),
                asset.getSubEventId(),
                asset.getOriginalFilename()
        );
        dto.setStatus(asset.getStatus());
        dto.setContentHash(asset.getContentHash());
        dto.setFailureReason(asset.getFailureReason());
        return dto;
    }

    private void deleteStorageObjectQuietly(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) return;
        try {
            storageService.delete(objectKey);
            log.info("Deleted object from storage: {}", objectKey);
        } catch (Exception e) {
            log.warn("Failed to delete storage object '{}': {}", objectKey, e.getMessage());
        }
    }
}
