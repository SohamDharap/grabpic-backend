package com.grabpic.backend.controller;

import com.grabpic.backend.dto.response.ApiResponseDto;
import com.grabpic.backend.dto.response.PhotoUrlResponseDto;
import com.grabpic.backend.dto.response.UploadResponseDto;
import com.grabpic.backend.security.JwtUtil;
import com.grabpic.backend.service.PhotoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Slf4j
@RequiredArgsConstructor
public class PhotoController {

    private final PhotoService photoService;
    private final JwtUtil jwtUtil;

    /**
     * Get all photos for a main event.
     */
    @GetMapping("/api/events/{eventId}/photos")
    public ResponseEntity<List<UploadResponseDto>> getPhotosByEvent(
            @PathVariable Long eventId,
            @RequestAttribute("userId") Long photographerId) {

        log.info("Fetching all photos for event id={} by photographer={}", eventId, photographerId);
        List<UploadResponseDto> photos = photoService.getPhotosByEvent(eventId, photographerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(photos);
    }

    /**
     * Get all photos for a specific sub-event.
     */
    @GetMapping("/api/events/{eventId}/sub-events/{subEventId}/photos")
    public ResponseEntity<List<UploadResponseDto>> getPhotosBySubEvent(
            @PathVariable Long eventId,
            @PathVariable Long subEventId,
            @RequestAttribute("userId") Long photographerId) {

        log.info("Fetching photos for sub-event id={} under event id={} by photographer={}",
                subEventId, eventId, photographerId);
        List<UploadResponseDto> photos = photoService.getPhotosBySubEvent(eventId, subEventId, photographerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(photos);
    }

    /**
     * Public endpoint to refresh a signed URL for a matched asset (thumbnail or original).
     * Requires a valid HMAC-signed access token issued by face search to prevent assetId enumeration.
     */
    @GetMapping("/api/public/event/{publicToken}/photos/{assetId}/url")
    public ResponseEntity<PhotoUrlResponseDto> getPublicPhotoUrl(
            @PathVariable String publicToken,
            @PathVariable Long assetId,
            @RequestParam(value = "type", defaultValue = "thumbnail") String type,
            @RequestParam(value = "token") String accessToken) {

        if (!jwtUtil.validatePublicAssetAccessToken(accessToken, publicToken, assetId)) {
            throw new AccessDeniedException("Invalid or expired photo access token");
        }

        log.info("Public refreshing signed URL for token: {}, assetId: {}, type: {}", publicToken, assetId, type);
        PhotoUrlResponseDto response = photoService.getPhotoUrlByPublicToken(publicToken, assetId, type);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(response);
    }

    /**
     * Photographer endpoint to refresh a signed URL for a specific asset (thumbnail or original).
     */
    @GetMapping("/api/events/{eventId}/photos/{assetId}/url")
    public ResponseEntity<PhotoUrlResponseDto> getPhotographerPhotoUrl(
            @PathVariable Long eventId,
            @PathVariable Long assetId,
            @RequestAttribute("userId") Long photographerId,
            @RequestParam(value = "type", defaultValue = "thumbnail") String type) {

        log.info("Photographer refreshing signed URL for eventId: {}, assetId: {}, photographerId: {}, type: {}",
                eventId, assetId, photographerId, type);
        PhotoUrlResponseDto response = photoService.getPhotoUrlByPhotographer(eventId, assetId, photographerId, type);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(response);
    }

    /**
     * Public endpoint to request a short-lived V4 signed URL for the original full-resolution image.
     */
    @GetMapping("/api/public/event/{publicToken}/photos/{assetId}/original-url")
    public ResponseEntity<Map<String, String>> getPublicOriginalUrl(
            @PathVariable String publicToken,
            @PathVariable Long assetId,
            @RequestParam(value = "token") String accessToken) {

        if (!jwtUtil.validatePublicAssetAccessToken(accessToken, publicToken, assetId)) {
            throw new AccessDeniedException("Invalid or expired photo access token");
        }

        log.info("Requesting original signed URL for public token: {}, assetId: {}", publicToken, assetId);
        String signedUrl = photoService.getOriginalPhotoUrlByPublicToken(publicToken, assetId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(Map.of("assetId", String.valueOf(assetId), "originalUrl", signedUrl));
    }

    /**
     * Photographer endpoint to request a short-lived V4 signed URL for the original full-resolution image.
     */
    @GetMapping("/api/events/{eventId}/photos/{assetId}/original-url")
    public ResponseEntity<Map<String, String>> getPhotographerOriginalUrl(
            @PathVariable Long eventId,
            @PathVariable Long assetId,
            @RequestAttribute("userId") Long photographerId) {

        log.info("Requesting original signed URL for eventId: {}, assetId: {}, photographerId: {}",
                eventId, assetId, photographerId);
        String signedUrl = photoService.getOriginalPhotoUrlByPhotographer(eventId, assetId, photographerId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(Map.of("assetId", String.valueOf(assetId), "originalUrl", signedUrl));
    }

    /**
     * Hard delete a single photo asset.
     */
    @DeleteMapping("/api/events/{eventId}/photos/{assetId}")
    public ResponseEntity<ApiResponseDto> deletePhoto(
            @PathVariable Long eventId,
            @PathVariable Long assetId,
            @RequestAttribute("userId") Long photographerId) {

        log.info("Deleting photo asset id={} from event id={} by photographer={}", assetId, eventId, photographerId);
        photoService.deletePhoto(eventId, assetId, photographerId);
        return ResponseEntity.ok(new ApiResponseDto(true, "Photo asset id=" + assetId + " deleted successfully."));
    }
}
