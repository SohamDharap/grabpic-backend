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
public class EventPhotographersResponseDto {

    private Long eventId;
    private String eventName;
    private Long primaryPhotographerId;
    private List<PhotographerResponseDto> photographers;
}
