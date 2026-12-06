package com.grabpic.backend.service;

import com.grabpic.backend.dto.request.CompleteUploadRequestDto;
import com.grabpic.backend.dto.request.PresignUploadRequestDto;
import com.grabpic.backend.dto.response.BulkUploadResponseDto;
import com.grabpic.backend.dto.response.PresignUploadResponseDto;

public interface UploadService {

    /**
     * Validates metadata, checks duplicates, creates PENDING_UPLOAD asset records,
     * and generates short-lived V4 signed PUT URLs for direct frontend-to-GCS upload.
     *
     * @param eventId        the target event ID
     * @param request        file metadata list and optional subEventId
     * @param photographerId the authenticated photographer ID
     * @return presigned upload URLs and asset IDs
     */
    PresignUploadResponseDto presignUploads(Long eventId, PresignUploadRequestDto request, Long photographerId);

    /**
     * Verifies that directly uploaded objects exist in GCS, transitions assets to UPLOADED,
     * and triggers asynchronous thumbnail generation + face embedding extraction.
     *
     * @param eventId        the target event ID
     * @param request        list of assetIds to finalize
     * @param photographerId the authenticated photographer ID
     * @return bulk upload status summary
     */
    BulkUploadResponseDto completeUploads(Long eventId, CompleteUploadRequestDto request, Long photographerId);
}
