package com.grabpic.backend.controller;

import com.grabpic.backend.dto.request.CompleteUploadRequestDto;
import com.grabpic.backend.dto.request.PresignUploadRequestDto;
import com.grabpic.backend.dto.response.BulkUploadResponseDto;
import com.grabpic.backend.dto.response.PresignUploadResponseDto;
import com.grabpic.backend.service.UploadService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@Slf4j
@RequiredArgsConstructor
public class UploadController {

    private final UploadService uploadService;

    /**
     * Step 1 of direct-to-GCS upload:
     * Validates file metadata, creates PENDING_UPLOAD records, and returns V4 signed PUT URLs.
     */
    @PostMapping("/api/events/{eventId}/upload/presign")
    public ResponseEntity<PresignUploadResponseDto> presignUploads(
            @PathVariable Long eventId,
            @Valid @RequestBody PresignUploadRequestDto request,
            @RequestAttribute("userId") Long photographerId) {

        log.info("Presign upload request for eventId={}, subEventId={}, fileCount={}, photographerId={}",
                eventId, request.getSubEventId(), request.getFiles().size(), photographerId);

        PresignUploadResponseDto response = uploadService.presignUploads(eventId, request, photographerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(response);
    }

    /**
     * Step 3 of direct-to-GCS upload:
     * Verifies uploaded objects exist in GCS, marks assets UPLOADED, and triggers async thumbnail + face processing.
     */
    @PostMapping("/api/events/{eventId}/upload/complete")
    public ResponseEntity<BulkUploadResponseDto> completeUploads(
            @PathVariable Long eventId,
            @Valid @RequestBody CompleteUploadRequestDto request,
            @RequestAttribute("userId") Long photographerId) {

        log.info("Complete upload request for eventId={}, assetCount={}, photographerId={}",
                eventId, request.getAssetIds().size(), photographerId);

        BulkUploadResponseDto response = uploadService.completeUploads(eventId, request, photographerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(response);
    }
}
