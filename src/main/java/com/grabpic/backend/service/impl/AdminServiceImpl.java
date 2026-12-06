package com.grabpic.backend.service.impl;

import com.grabpic.backend.dto.request.AssignEventPhotographersDto;
import com.grabpic.backend.dto.request.CreatePhotographerDto;
import com.grabpic.backend.dto.response.EventPhotographersResponseDto;
import com.grabpic.backend.dto.response.EventResponseDto;
import com.grabpic.backend.dto.response.PhotographerResponseDto;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.entity.EventPhotographer;
import com.grabpic.backend.entity.UserDetails;
import com.grabpic.backend.enums.UserRole;
import com.grabpic.backend.exception.ResourceNotFoundException;
import com.grabpic.backend.repository.EventPhotographerRepository;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.repository.UserRepository;
import com.grabpic.backend.service.AdminService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminServiceImpl implements AdminService {

    private final UserRepository userRepository;
    private final EventRepository eventRepository;
    private final EventPhotographerRepository eventPhotographerRepository;

    @Override
    public PhotographerResponseDto createPhotographer(CreatePhotographerDto request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new RuntimeException("Email already exists: " + request.getEmail());
        }

        UserDetails photographer = UserDetails.builder()
                .firstname(request.getFirstname())
                .lastname(request.getLastname())
                .email(request.getEmail())
                .phoneNumber(request.getPhoneNumber())
                .role(UserRole.PHOTOGRAPHER)
                .gender(request.getGender())
                .age(request.getAge())
                .isActive(true)
                .build();

        UserDetails savedPhotographer = userRepository.save(photographer);
        return mapToResponseDto(savedPhotographer);
    }

    @Override
    public PhotographerResponseDto activatePhotographer(Long photographerId) {
        UserDetails photographer = userRepository.findById(photographerId)
                .orElseThrow(() -> new ResourceNotFoundException("Photographer not found with id: " + photographerId));

        if (photographer.getRole() != UserRole.PHOTOGRAPHER) {
            throw new IllegalArgumentException("User is not a photographer");
        }

        photographer.setIsActive(true);
        UserDetails updatedPhotographer = userRepository.save(photographer);
        return mapToResponseDto(updatedPhotographer);
    }

    @Override
    public PhotographerResponseDto deactivatePhotographer(Long photographerId) {
        UserDetails photographer = userRepository.findById(photographerId)
                .orElseThrow(() -> new ResourceNotFoundException("Photographer not found with id: " + photographerId));

        if (photographer.getRole() != UserRole.PHOTOGRAPHER) {
            throw new IllegalArgumentException("User is not a photographer");
        }

        photographer.setIsActive(false);
        UserDetails updatedPhotographer = userRepository.save(photographer);
        return mapToResponseDto(updatedPhotographer);
    }

    @Override
    public List<PhotographerResponseDto> getAllPhotographers(Boolean active) {
        List<UserDetails> users = (active != null)
                ? userRepository.findByRoleAndIsActive(UserRole.PHOTOGRAPHER, active)
                : userRepository.findByRole(UserRole.PHOTOGRAPHER);
        return users.stream()
                .map(this::mapToResponseDto)
                .collect(Collectors.toList());
    }

    // ── Event & Multi-Photographer Assignment Management ──────────────────────

    @Override
    public List<EventResponseDto> getAllEvents() {
        return eventRepository.findByIsActiveAndParentEventIdIsNull(true).stream()
                .map(this::mapEventToResponseDto)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public EventPhotographersResponseDto assignPhotographersToEvent(
            Long eventId, AssignEventPhotographersDto request, Long adminId) {

        EventDetails event = eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(eventId, true)
                .orElseThrow(() -> new ResourceNotFoundException("Active main event not found with id: " + eventId));

        Set<Long> uniqueIds = new LinkedHashSet<>(request.getPhotographerIds());

        for (Long photographerId : uniqueIds) {
            UserDetails photographer = userRepository.findById(photographerId)
                    .orElseThrow(() -> new ResourceNotFoundException("Photographer not found with id: " + photographerId));

            if (photographer.getRole() != UserRole.PHOTOGRAPHER) {
                throw new IllegalArgumentException("User id=" + photographerId + " is not a photographer");
            }
            if (!Boolean.TRUE.equals(photographer.getIsActive())) {
                throw new IllegalArgumentException("Photographer id=" + photographerId + " is inactive");
            }

            if (event.getPhotographerId().equals(photographerId)) {
                continue;
            }

            if (!eventPhotographerRepository.existsByEventIdAndPhotographerId(eventId, photographerId)) {
                EventPhotographer assignment = EventPhotographer.builder()
                        .eventId(eventId)
                        .photographerId(photographerId)
                        .assignedBy(adminId)
                        .build();
                eventPhotographerRepository.save(assignment);
                log.info("Assigned photographerId={} to eventId={} by adminId={}", photographerId, eventId, adminId);
            }
        }

        return buildEventPhotographersResponse(event);
    }

    @Override
    public EventPhotographersResponseDto getEventPhotographers(Long eventId) {
        EventDetails event = eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(eventId, true)
                .orElseThrow(() -> new ResourceNotFoundException("Active main event not found with id: " + eventId));

        return buildEventPhotographersResponse(event);
    }

    @Override
    @Transactional
    public EventPhotographersResponseDto removePhotographerFromEvent(Long eventId, Long photographerId) {
        EventDetails event = eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(eventId, true)
                .orElseThrow(() -> new ResourceNotFoundException("Active main event not found with id: " + eventId));

        if (event.getPhotographerId().equals(photographerId)) {
            throw new IllegalArgumentException(
                    "Cannot remove primary event owner (photographerId=" + photographerId + ") from eventId=" + eventId);
        }

        EventPhotographer assignment = eventPhotographerRepository
                .findByEventIdAndPhotographerId(eventId, photographerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Photographer id=" + photographerId + " is not assigned to event id=" + eventId));

        eventPhotographerRepository.delete(assignment);
        log.info("Removed photographerId={} from eventId={}", photographerId, eventId);

        return buildEventPhotographersResponse(event);
    }

    @Override
    public List<EventResponseDto> getEventsForPhotographer(Long photographerId) {
        UserDetails photographer = userRepository.findById(photographerId)
                .orElseThrow(() -> new ResourceNotFoundException("Photographer not found with id: " + photographerId));

        if (photographer.getRole() != UserRole.PHOTOGRAPHER) {
            throw new IllegalArgumentException("User id=" + photographerId + " is not a photographer");
        }

        Map<Long, EventDetails> eventsById = new LinkedHashMap<>();

        // 1. Events owned directly
        for (EventDetails owned : eventRepository
                .findByPhotographerIdAndIsActiveAndParentEventIdIsNull(photographerId, true)) {
            eventsById.put(owned.getId(), owned);
        }

        // 2. Events assigned via td_event_photographers
        for (EventPhotographer assignment : eventPhotographerRepository.findByPhotographerId(photographerId)) {
            if (!eventsById.containsKey(assignment.getEventId())) {
                eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(assignment.getEventId(), true)
                        .ifPresent(assigned -> eventsById.put(assigned.getId(), assigned));
            }
        }

        return eventsById.values().stream()
                .map(this::mapEventToResponseDto)
                .collect(Collectors.toList());
    }

    // ── Private Helpers ───────────────────────────────────────────────────────

    private EventPhotographersResponseDto buildEventPhotographersResponse(EventDetails event) {
        Set<Long> photographerIds = new LinkedHashSet<>();
        photographerIds.add(event.getPhotographerId());

        for (EventPhotographer ep : eventPhotographerRepository.findByEventId(event.getId())) {
            photographerIds.add(ep.getPhotographerId());
        }

        List<PhotographerResponseDto> photographers = userRepository.findAllById(photographerIds).stream()
                .map(this::mapToResponseDto)
                .collect(Collectors.toList());

        return EventPhotographersResponseDto.builder()
                .eventId(event.getId())
                .eventName(event.getName())
                .primaryPhotographerId(event.getPhotographerId())
                .photographers(photographers)
                .build();
    }

    private PhotographerResponseDto mapToResponseDto(UserDetails user) {
        PhotographerResponseDto response = new PhotographerResponseDto();
        response.setId(user.getId());
        response.setFirstname(user.getFirstname());
        response.setLastname(user.getLastname());
        response.setEmail(user.getEmail());
        response.setPhoneNumber(user.getPhoneNumber());
        response.setRole(user.getRole());
        response.setGender(user.getGender());
        response.setAge(user.getAge());
        response.setIsActive(user.getIsActive());
        response.setCreatedAt(user.getCreatedAt());
        response.setUpdatedAt(user.getUpdatedAt());
        return response;
    }

    private EventResponseDto mapEventToResponseDto(EventDetails event) {
        EventResponseDto dto = new EventResponseDto();
        dto.setId(event.getId());
        dto.setName(event.getName());
        dto.setVenue(event.getVenue());
        dto.setEventDate(event.getEventDate());
        dto.setOwnerName(event.getOwnerName());
        dto.setOwnerContact(event.getOwnerContact());
        dto.setPhotographerId(event.getPhotographerId());
        dto.setPublicToken(event.getPublicToken());
        dto.setIsActive(event.getIsActive());
        dto.setParentEventId(event.getParentEventId());
        dto.setDescription(event.getDescription());
        dto.setCreatedAt(event.getCreatedAt());
        dto.setUpdatedAt(event.getUpdatedAt());
        return dto;
    }
}
