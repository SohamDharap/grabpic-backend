package com.grabpic.backend.service.impl;

import com.grabpic.backend.config.properties.GcpStorageProperties;
import com.grabpic.backend.config.properties.StorageProperties;
import com.grabpic.backend.config.properties.UploadProperties;
import com.grabpic.backend.dto.request.CompleteUploadRequestDto;
import com.grabpic.backend.dto.request.PresignUploadRequestDto;
import com.grabpic.backend.dto.request.PresignUploadRequestDto.FileMetadata;
import com.grabpic.backend.dto.response.BulkUploadResponseDto;
import com.grabpic.backend.dto.response.PresignUploadResponseDto;
import com.grabpic.backend.dto.response.PresignUploadResponseDto.PresignedUploadItemDto;
import com.grabpic.backend.dto.response.UploadResponseDto;
import com.grabpic.backend.entity.AssetDetails;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.exception.ResourceNotFoundException;
import com.grabpic.backend.exception.StorageSigningException;
import com.grabpic.backend.repository.AssetRepository;
import com.grabpic.backend.repository.EventPhotographerRepository;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.service.AsyncFaceProcessingService;
import com.grabpic.backend.service.StorageService;
import com.grabpic.backend.service.StorageService.StorageObjectInfo;
import com.grabpic.backend.service.UploadService;
import com.grabpic.backend.util.ObjectKeyGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class UploadServiceImpl implements UploadService {

    private static final String STATUS_PENDING_UPLOAD = "PENDING_UPLOAD";
    private static final String STATUS_UPLOADED = "UPLOADED";
    private static final String STATUS_FAILED = "FAILED";
    private static final Duration PRESIGN_PUT_DURATION = Duration.ofMinutes(15);

    private final EventRepository eventRepository;
    private final EventPhotographerRepository eventPhotographerRepository;
    private final AssetRepository assetRepository;
    private final AsyncFaceProcessingService asyncFaceProcessingService;
    private final StorageService storageService;

    private final GcpStorageProperties gcpStorageProperties;
    private final UploadProperties uploadProperties;
    private final StorageProperties storageProperties;

    @Override
    public PresignUploadResponseDto presignUploads(Long eventId, PresignUploadRequestDto request, Long photographerId) {
        EventDetails event = validateEventOwnership(eventId, photographerId);

        if (request.getSubEventId() != null) {
            validateSubEventOwnership(request.getSubEventId(), eventId, photographerId);
        }

        List<FileMetadata> files = request.getFiles();
        int maxFiles = uploadProperties.getMaxFiles();
        if (files.size() > maxFiles) {
            throw new IllegalArgumentException("Too many files. Maximum allowed per request is " + maxFiles + ".");
        }

        long maxSizeBytes = uploadProperties.getMaxImageSizeMb() * 1024 * 1024;
        List<PresignedUploadItemDto> items = new ArrayList<>();
        int readyCount = 0;
        int duplicateCount = 0;
        int rejectedCount = 0;

        for (FileMetadata file : files) {
            String filename = file.getFilename();
            String contentType = file.getContentType().trim().toLowerCase();

            if (!isAllowedContentType(contentType)) {
                rejectedCount++;
                items.add(PresignedUploadItemDto.builder()
                        .originalFilename(filename)
                        .contentType(contentType)
                        .status(STATUS_FAILED)
                        .duplicate(false)
                        .message("Unsupported file type. Allowed types: " + uploadProperties.getAllowedContentTypes())
                        .build());
                continue;
            }

            if (file.getSize() > maxSizeBytes) {
                rejectedCount++;
                items.add(PresignedUploadItemDto.builder()
                        .originalFilename(filename)
                        .contentType(contentType)
                        .status(STATUS_FAILED)
                        .duplicate(false)
                        .message("File exceeds maximum allowed size of " + uploadProperties.getMaxImageSizeMb() + " MB.")
                        .build());
                continue;
            }

            // Optional client-supplied SHA-256 deduplication check
            if (file.getContentHash() != null && !file.getContentHash().isBlank()) {
                Optional<AssetDetails> existingOpt = assetRepository
                        .findFirstByEventIdAndContentHashAndIsDeleted(event.getId(), file.getContentHash(), false);
                if (existingOpt.isPresent() && !STATUS_PENDING_UPLOAD.equals(existingOpt.get().getStatus())) {
                    AssetDetails existing = existingOpt.get();
                    duplicateCount++;
                    items.add(PresignedUploadItemDto.builder()
                            .assetId(existing.getId())
                            .originalFilename(filename)
                            .objectKey(existing.getAssetUrl())
                            .contentType(existing.getContentType())
                            .status(existing.getStatus())
                            .duplicate(true)
                            .message("Duplicate file detected — upload skipped.")
                            .build());
                    continue;
                }
            }

            String objectKey = ObjectKeyGenerator.generateOriginalKey(
                    gcpStorageProperties, event.getId(), file.getContentHash(), filename);

            String uploadUrl;
            try {
                uploadUrl = storageService.generateSignedUploadUrl(objectKey, contentType, PRESIGN_PUT_DURATION);
            } catch (Exception e) {
                log.error("Failed to generate signed PUT URL for eventId={}, filename='{}': {}",
                        eventId, filename, e.getMessage());
                throw new StorageSigningException("Failed to generate signed upload URL: " + e.getMessage(), e);
            }

            AssetDetails pendingAsset = AssetDetails.builder()
                    .eventId(event.getId())
                    .subEventId(request.getSubEventId())
                    .photographerId(photographerId)
                    .assetUrl(objectKey)
                    .thumbnailUrl(null)
                    .size(file.getSize())
                    .originalFilename(filename)
                    .contentType(contentType)
                    .contentHash(file.getContentHash())
                    .status(STATUS_PENDING_UPLOAD)
                    .isDeleted(false)
                    .build();

            AssetDetails saved = assetRepository.save(pendingAsset);
            readyCount++;

            items.add(PresignedUploadItemDto.builder()
                    .assetId(saved.getId())
                    .originalFilename(filename)
                    .objectKey(objectKey)
                    .uploadUrl(uploadUrl)
                    .contentType(contentType)
                    .status(STATUS_PENDING_UPLOAD)
                    .duplicate(false)
                    .message("Signed upload URL generated.")
                    .build());
        }

        log.info("Presigned {} upload(s) for eventId={} (ready={}, duplicate={}, rejected={})",
                files.size(), eventId, readyCount, duplicateCount, rejectedCount);

        return PresignUploadResponseDto.builder()
                .totalRequested(files.size())
                .readyCount(readyCount)
                .duplicateCount(duplicateCount)
                .rejectedCount(rejectedCount)
                .items(items)
                .build();
    }

    @Override
    public BulkUploadResponseDto completeUploads(Long eventId, CompleteUploadRequestDto request, Long photographerId) {
        validateEventOwnership(eventId, photographerId);

        List<Long> assetIds = request.getAssetIds();
        if (assetIds.size() > uploadProperties.getMaxFiles()) {
            throw new IllegalArgumentException("Too many assets in completion batch. Maximum allowed is "
                    + uploadProperties.getMaxFiles() + ".");
        }

        long maxSizeBytes = uploadProperties.getMaxImageSizeMb() * 1024 * 1024;
        List<UploadResponseDto> results = new ArrayList<>();

        for (Long assetId : assetIds) {
            Optional<AssetDetails> assetOpt = assetRepository.findByIdAndEventId(assetId, eventId);
            if (assetOpt.isEmpty() || Boolean.TRUE.equals(assetOpt.get().getIsDeleted())) {
                results.add(UploadResponseDto.fileFailure("asset#" + assetId,
                        "Asset not found under event id=" + eventId));
                continue;
            }

            AssetDetails asset = assetOpt.get();

            // Idempotent handling if already finalized
            if (!STATUS_PENDING_UPLOAD.equals(asset.getStatus()) && !STATUS_FAILED.equals(asset.getStatus())) {
                results.add(toUploadResponseDto(asset));
                continue;
            }

            Optional<StorageObjectInfo> objectInfoOpt = storageService.getObjectInfo(asset.getAssetUrl());
            if (objectInfoOpt.isEmpty()) {
                log.warn("Upload completion rejected: object missing in GCS for assetId={}, key='{}'",
                        asset.getId(), asset.getAssetUrl());
                asset.setStatus(STATUS_FAILED);
                asset.setFailureReason("Uploaded object not found in cloud storage.");
                assetRepository.save(asset);
                results.add(UploadResponseDto.fileFailure(asset.getOriginalFilename(),
                        "Uploaded file not found in cloud storage."));
                continue;
            }

            StorageObjectInfo info = objectInfoOpt.get();
            if (info.size() <= 0 || info.size() > maxSizeBytes) {
                log.warn("Upload completion rejected: invalid size={} bytes for assetId={}", info.size(), asset.getId());
                asset.setStatus(STATUS_FAILED);
                asset.setFailureReason("Uploaded object size is invalid or exceeds " + uploadProperties.getMaxImageSizeMb() + " MB.");
                assetRepository.save(asset);
                if (storageProperties.isDeleteOnUploadFailure()) {
                    storageService.delete(asset.getAssetUrl());
                }
                results.add(UploadResponseDto.fileFailure(asset.getOriginalFilename(),
                        "Uploaded file size is invalid or exceeds limit."));
                continue;
            }

            asset.setSize(info.size());
            if (info.contentType() != null && !info.contentType().isBlank()) {
                asset.setContentType(info.contentType());
            }
            asset.setStatus(STATUS_UPLOADED);
            asset.setFailureReason(null);
            AssetDetails saved = assetRepository.save(asset);

            asyncFaceProcessingService.processAssetFaceEmbeddings(saved.getId(), saved.getAssetUrl());

            log.info("Completed direct-to-GCS upload for assetId={}, eventId={}, size={}B",
                    saved.getId(), eventId, saved.getSize());

            results.add(toUploadResponseDto(saved));
        }

        return BulkUploadResponseDto.of(results);
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private UploadResponseDto toUploadResponseDto(AssetDetails asset) {
        String returnAssetUrl = resolveReturnUrl(asset.getAssetUrl());
        String returnThumbnailUrl = resolveReturnUrl(asset.getThumbnailUrl());

        UploadResponseDto dto = UploadResponseDto.uploaded(
                asset.getId(),
                returnAssetUrl,
                returnThumbnailUrl,
                asset.getSize(),
                asset.getEventId(),
                asset.getSubEventId(),
                asset.getOriginalFilename(),
                asset.getContentHash()
        );
        dto.setStatus(asset.getStatus());
        return dto;
    }

    private String resolveReturnUrl(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return null;
        }
        if (storageProperties.isUseSignedUrlsForUploadResponses()) {
            try {
                Duration duration = Duration.ofMinutes(gcpStorageProperties.getSignedUrl().getDurationMinutes());
                return storageService.generateSignedUrl(objectKey, duration);
            } catch (Exception e) {
                log.error("Could not generate signed URL for upload response (key={}): {}", objectKey, e.getMessage());
                return null;
            }
        }
        return null;
    }

    private boolean isAllowedContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return false;
        }
        return uploadProperties.getAllowedContentTypes().stream()
                .anyMatch(allowed -> allowed.equalsIgnoreCase(contentType));
    }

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

    private void validateSubEventOwnership(Long subEventId, Long eventId, Long photographerId) {
        EventDetails subEvent = eventRepository.findById(subEventId)
                .orElseThrow(() -> new ResourceNotFoundException("Sub-event not found with id: " + subEventId));
        if (!eventId.equals(subEvent.getParentEventId())) {
            throw new IllegalArgumentException("Sub-event id=" + subEventId + " does not belong to event id=" + eventId);
        }
    }
}
