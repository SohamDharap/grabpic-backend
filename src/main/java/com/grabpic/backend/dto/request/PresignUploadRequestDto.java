package com.grabpic.backend.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PresignUploadRequestDto {

    /**
     * Optional sub-event ID within the event. Null means main event.
     */
    private Long subEventId;

    @NotEmpty(message = "At least one file metadata entry is required")
    @Valid
    private List<FileMetadata> files;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FileMetadata {

        @NotBlank(message = "Filename is required")
        private String filename;

        @NotBlank(message = "Content type is required")
        private String contentType;

        @NotNull(message = "File size in bytes is required")
        @Positive(message = "File size must be positive")
        private Long size;

        /**
         * Optional SHA-256 hex digest computed by the client for pre-upload deduplication.
         */
        private String contentHash;
    }
}
