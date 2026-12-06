package com.grabpic.backend.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssignEventPhotographersDto {

    @NotEmpty(message = "At least one photographerId is required")
    private List<@NotNull(message = "photographerId cannot be null") Long> photographerIds;
}
