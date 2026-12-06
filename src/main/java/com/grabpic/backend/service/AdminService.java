package com.grabpic.backend.service;

import com.grabpic.backend.dto.request.AssignEventPhotographersDto;
import com.grabpic.backend.dto.request.CreatePhotographerDto;
import com.grabpic.backend.dto.response.EventPhotographersResponseDto;
import com.grabpic.backend.dto.response.EventResponseDto;
import com.grabpic.backend.dto.response.PhotographerResponseDto;

import java.util.List;

public interface AdminService {

    PhotographerResponseDto createPhotographer(CreatePhotographerDto request);

    PhotographerResponseDto activatePhotographer(Long photographerId);

    PhotographerResponseDto deactivatePhotographer(Long photographerId);

    List<PhotographerResponseDto> getAllPhotographers(Boolean active);

    // ── Event & Multi-Photographer Assignment Management ──────────────────────

    List<EventResponseDto> getAllEvents();

    EventPhotographersResponseDto assignPhotographersToEvent(
            Long eventId, AssignEventPhotographersDto request, Long adminId);

    EventPhotographersResponseDto getEventPhotographers(Long eventId);

    EventPhotographersResponseDto removePhotographerFromEvent(Long eventId, Long photographerId);

    List<EventResponseDto> getEventsForPhotographer(Long photographerId);
}
