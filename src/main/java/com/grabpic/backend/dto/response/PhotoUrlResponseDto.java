package com.grabpic.backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Lightweight response DTO for refreshing signed URLs without re-running
 * heavy search or full entity list queries.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PhotoUrlResponseDto {

    private Long assetId;

    /**
     * The requested fresh signed URL (thumbnail or original).
     */
    private String url;

    /**
     * Type of the requested URL: "thumbnail" or "original".
     */
    private String type;
}
