package com.grabpic.backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PresignUploadResponseDto {

    private int totalRequested;
    private int readyCount;
    private int duplicateCount;
    private int rejectedCount;
    private List<PresignedUploadItemDto> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PresignedUploadItemDto {
        private Long assetId;
        private String originalFilename;
        private String objectKey;
        private String uploadUrl;
        private String contentType;
        private String status;
        private boolean duplicate;
        private String message;
    }
}
