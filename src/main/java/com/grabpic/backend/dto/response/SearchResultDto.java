package com.grabpic.backend.dto.response;

import lombok.Data;

@Data
public class SearchResultDto {

    private Long assetId;
    private String assetUrl;
    private String thumbnailUrl;
    private Double similarityScore;
    private String accessToken;

    public SearchResultDto(Long assetId, String assetUrl, String thumbnailUrl, Double similarityScore) {
        this.assetId = assetId;
        this.assetUrl = assetUrl;
        this.thumbnailUrl = thumbnailUrl;
        this.similarityScore = similarityScore;
    }

    public SearchResultDto(Long assetId, String assetUrl, String thumbnailUrl, Double similarityScore, String accessToken) {
        this.assetId = assetId;
        this.assetUrl = assetUrl;
        this.thumbnailUrl = thumbnailUrl;
        this.similarityScore = similarityScore;
        this.accessToken = accessToken;
    }
}
