package com.grabpic.backend.dto.request;

import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CompleteUploadRequestDto {

    @NotEmpty(message = "At least one assetId is required to complete upload")
    private List<Long> assetIds;
}
