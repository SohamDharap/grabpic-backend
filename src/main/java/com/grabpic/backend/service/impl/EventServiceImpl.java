package com.grabpic.backend.service.impl;

import com.grabpic.backend.config.properties.GcpStorageProperties;
import com.grabpic.backend.dto.request.CreateEventDto;
import com.grabpic.backend.dto.request.CreateSubEventDto;
import com.grabpic.backend.dto.request.UpdateEventDto;
import com.grabpic.backend.dto.response.EventResponseDto;
import com.grabpic.backend.dto.response.PublicEventDetailsDto;
import com.grabpic.backend.entity.AssetDetails;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.entity.EventPhotographer;
import com.grabpic.backend.entity.UserDetails;
import com.grabpic.backend.repository.AssetRepository;
import com.grabpic.backend.repository.EventPhotographerRepository;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.repository.FaceEmbeddingRepository;
import com.grabpic.backend.repository.UserRepository;
import com.grabpic.backend.service.EventService;
import com.grabpic.backend.service.StorageService;
import com.grabpic.backend.util.ObjectKeyGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class EventServiceImpl implements EventService {

    private final EventRepository eventRepository;
    private final EventPhotographerRepository eventPhotographerRepository;
    private final UserRepository userRepository;
    private final AssetRepository assetRepository;
    private final FaceEmbeddingRepository faceEmbeddingRepository;
    private final StorageService storageService;
    private final GcpStorageProperties gcpStorageProperties;

    // ── Main event operations ────────────────────────────────────────────────

    @Override
    public EventResponseDto createEvent(CreateEventDto request, Long photographerId) {
        EventDetails event = EventDetails.builder()
                .name(request.getName())
                .venue(request.getVenue())
                .eventDate(request.getEventDate())
                .ownerName(request.getOwnerName())
                .ownerContact(request.getOwnerContact())
                .photographerId(photographerId)
                .isActive(true)
                .build();

        EventDetails savedEvent = eventRepository.save(event);
        log.info("Created main event id={} for photographer={}", savedEvent.getId(), photographerId);
        return mapToResponseDto(savedEvent, false);
    }

    @Override
    public List<EventResponseDto> getEventsByPhotographer(Long photographerId) {
        Map<Long, EventDetails> eventsById = new LinkedHashMap<>();

        for (EventDetails owned : eventRepository
                .findByPhotographerIdAndIsActiveAndParentEventIdIsNull(photographerId, true)) {
            eventsById.put(owned.getId(), owned);
        }

        for (EventPhotographer assignment : eventPhotographerRepository.findByPhotographerId(photographerId)) {
            if (!eventsById.containsKey(assignment.getEventId())) {
                eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(assignment.getEventId(), true)
                        .ifPresent(assigned -> eventsById.put(assigned.getId(), assigned));
            }
        }

        return eventsById.values().stream()
                .map(e -> mapToResponseDto(e, false))
                .collect(Collectors.toList());
    }

    @Override
    public EventResponseDto getEventByPublicToken(String publicToken) {
        UUID tokenUuid = UUID.fromString(publicToken);
        EventDetails event = eventRepository.findByPublicTokenAndIsActive(tokenUuid, true)
                .orElseThrow(() -> new RuntimeException("Event not found or inactive"));
        return mapToResponseDto(event, false);
    }

    @Override
    public PublicEventDetailsDto getPublicEventDetails(String publicToken) {
        UUID tokenUuid = UUID.fromString(publicToken);
        EventDetails event = eventRepository.findByPublicTokenAndIsActive(tokenUuid, true)
                .orElseThrow(() -> new RuntimeException("Event not found or inactive"));

        UserDetails photographer = userRepository.findById(event.getPhotographerId()).orElse(null);
        String photographerName = null;
        if (photographer != null) {
            String first = photographer.getFirstname() != null ? photographer.getFirstname().trim() : "";
            String last = photographer.getLastname() != null ? photographer.getLastname().trim() : "";
            String combined = (first + " " + last).trim();
            photographerName = combined.isEmpty() ? null : combined;
        }

        return PublicEventDetailsDto.builder()
                .name(event.getName())
                .venue(event.getVenue())
                .eventDate(event.getEventDate())
                .description(event.getDescription())
                .ownerName(event.getOwnerName())
                .photographerName(photographerName)
                .photographerPhone(photographer != null ? photographer.getPhoneNumber() : null)
                .photographerEmail(photographer != null ? photographer.getEmail() : null)
                .build();
    }

    @Override
    public EventResponseDto getEventById(Long eventId, Long photographerId) {
        EventDetails event = findAccessibleMainEvent(eventId, photographerId);
        List<EventResponseDto> subEvents = eventRepository
                .findByParentEventIdAndIsActive(eventId, true)
                .stream()
                .map(e -> mapToResponseDto(e, false))
                .collect(Collectors.toList());
        EventResponseDto dto = mapToResponseDto(event, false);
        dto.setSubEvents(subEvents);
        return dto;
    }

    @Override
    public EventResponseDto updateEvent(Long eventId, UpdateEventDto request, Long photographerId) {
        EventDetails event = findOwnedMainEvent(eventId, photographerId);
        applyUpdates(event, request);
        EventDetails saved = eventRepository.save(event);
        log.info("Updated event id={}", eventId);
        return mapToResponseDto(saved, false);
    }

    @Override
    @Transactional
    public void deleteEvent(Long eventId, Long photographerId) {
        EventDetails event = findOwnedMainEvent(eventId, photographerId);

        // 1. Hard delete all sub-events and their photos/embeddings
        List<EventDetails> subEvents = eventRepository.findByParentEventId(eventId);
        for (EventDetails subEvent : subEvents) {
            List<AssetDetails> subAssets = assetRepository.findBySubEventId(subEvent.getId());
            for (AssetDetails asset : subAssets) {
                deleteAssetCompletely(asset);
            }
            eventRepository.delete(subEvent);
            log.info("Deleted sub-event id={} under parent event id={}", subEvent.getId(), eventId);
        }

        // 2. Hard delete all main-event level assets
        List<AssetDetails> mainAssets = assetRepository.findByEventId(eventId);
        for (AssetDetails asset : mainAssets) {
            deleteAssetCompletely(asset);
        }

        // 3. Clean up any remaining objects in GCS under event prefix
        try {
            String eventPrefix = ObjectKeyGenerator.generateEventPrefix(gcpStorageProperties, eventId);
            storageService.deletePrefix(eventPrefix);
        } catch (Exception e) {
            log.warn("Prefix deletion for event {} had errors: {}", eventId, e.getMessage());
        }

        // 4. Clean up photographer assignments & hard delete main event record
        eventPhotographerRepository.deleteByEventId(eventId);
        eventRepository.delete(event);
        log.info("Deleted main event id={} and all associated assets from storage and DB", eventId);
    }

    // ── Sub-event operations ─────────────────────────────────────────────────

    @Override
    public EventResponseDto createSubEvent(Long parentEventId, CreateSubEventDto request, Long photographerId) {
        EventDetails parent = findAccessibleMainEvent(parentEventId, photographerId);

        if (parent.getParentEventId() != null) {
            throw new RuntimeException(
                    "Cannot create a sub-event of a sub-event. Only one level of nesting is supported.");
        }

        EventDetails subEvent = EventDetails.builder()
                .name(request.getName())
                .venue(request.getVenue())
                .eventDate(request.getEventDate())
                .ownerName(request.getOwnerName())
                .ownerContact(request.getOwnerContact())
                .description(request.getDescription())
                .photographerId(photographerId)
                .parentEventId(parentEventId)
                .isActive(true)
                .build();

        EventDetails saved = eventRepository.save(subEvent);
        log.info("Created sub-event id={} under parent event id={} for photographer={}",
                saved.getId(), parentEventId, photographerId);
        return mapToResponseDto(saved, false);
    }

    @Override
    public List<EventResponseDto> getSubEvents(Long parentEventId, Long photographerId) {
        findAccessibleMainEvent(parentEventId, photographerId);
        return eventRepository
                .findByParentEventIdAndIsActive(parentEventId, true)
                .stream()
                .map(e -> mapToResponseDto(e, false))
                .collect(Collectors.toList());
    }

    @Override
    public EventResponseDto getSubEventById(Long parentEventId, Long subEventId, Long photographerId) {
        findAccessibleMainEvent(parentEventId, photographerId);
        EventDetails subEvent = eventRepository.findByIdAndParentEventIdAndIsActive(subEventId, parentEventId, true)
                .orElseThrow(() -> new RuntimeException(
                        "Sub-event not found with id: " + subEventId + " under event: " + parentEventId));
        return mapToResponseDto(subEvent, false);
    }

    @Override
    public EventResponseDto updateSubEvent(Long parentEventId, Long subEventId, UpdateEventDto request, Long photographerId) {
        findOwnedMainEvent(parentEventId, photographerId);
        EventDetails subEvent = findOwnedSubEvent(subEventId, parentEventId, photographerId);
        applyUpdates(subEvent, request);
        EventDetails saved = eventRepository.save(subEvent);
        log.info("Updated sub-event id={} under parent event id={}", subEventId, parentEventId);
        return mapToResponseDto(saved, false);
    }

    @Override
    @Transactional
    public void deleteSubEvent(Long parentEventId, Long subEventId, Long photographerId) {
        findOwnedMainEvent(parentEventId, photographerId);
        EventDetails subEvent = findOwnedSubEvent(subEventId, parentEventId, photographerId);

        // Hard delete all assets associated with this sub-event
        List<AssetDetails> subAssets = assetRepository.findBySubEventId(subEventId);
        for (AssetDetails asset : subAssets) {
            deleteAssetCompletely(asset);
        }

        // Hard delete sub-event record from DB
        eventRepository.delete(subEvent);
        log.info("Deleted sub-event id={} under parent event id={}", subEventId, parentEventId);
    }

    // ── Private helpers ──────────────────────────────────────────────────────

    private EventDetails findAccessibleMainEvent(Long eventId, Long photographerId) {
        EventDetails event = eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(eventId, true)
                .orElseThrow(() -> new RuntimeException("Event not found with id: " + eventId));
        boolean isOwner = event.getPhotographerId().equals(photographerId);
        boolean isAssigned = !isOwner && eventPhotographerRepository.existsByEventIdAndPhotographerId(eventId, photographerId);
        if (!isOwner && !isAssigned) {
            throw new RuntimeException("Event not found with id: " + eventId);
        }
        return event;
    }

    private EventDetails findOwnedMainEvent(Long eventId, Long photographerId) {
        return eventRepository.findByIdAndPhotographerIdAndIsActive(eventId, photographerId, true)
                .filter(e -> e.getParentEventId() == null)
                .orElseThrow(() -> new RuntimeException("Event not found with id: " + eventId));
    }

    private EventDetails findOwnedSubEvent(Long subEventId, Long parentEventId, Long photographerId) {
        return eventRepository.findByIdAndParentEventIdAndPhotographerIdAndIsActive(
                        subEventId, parentEventId, photographerId, true)
                .orElseThrow(() -> new RuntimeException(
                        "Sub-event not found with id: " + subEventId + " under event: " + parentEventId));
    }

    private void applyUpdates(EventDetails event, UpdateEventDto request) {
        if (request.getName() != null && !request.getName().isBlank()) {
            event.setName(request.getName());
        }
        if (request.getVenue() != null) {
            event.setVenue(request.getVenue());
        }
        if (request.getEventDate() != null) {
            event.setEventDate(request.getEventDate());
        }
        if (request.getOwnerName() != null) {
            event.setOwnerName(request.getOwnerName());
        }
        if (request.getOwnerContact() != null) {
            event.setOwnerContact(request.getOwnerContact());
        }
        if (request.getDescription() != null) {
            event.setDescription(request.getDescription());
        }
    }

    private EventResponseDto mapToResponseDto(EventDetails event, boolean includeSubEvents) {
        EventResponseDto response = new EventResponseDto();
        response.setId(event.getId());
        response.setName(event.getName());
        response.setVenue(event.getVenue());
        response.setEventDate(event.getEventDate());
        response.setOwnerName(event.getOwnerName());
        response.setOwnerContact(event.getOwnerContact());
        response.setPhotographerId(event.getPhotographerId());
        response.setPublicToken(event.getPublicToken());
        response.setIsActive(event.getIsActive());
        response.setCreatedAt(event.getCreatedAt());
        response.setUpdatedAt(event.getUpdatedAt());
        response.setParentEventId(event.getParentEventId());
        response.setDescription(event.getDescription());
        return response;
    }

    private void deleteAssetCompletely(AssetDetails asset) {
        if (asset == null) return;
        faceEmbeddingRepository.deleteByAssetId(asset.getId());
        deleteStorageObjectQuietly(asset.getAssetUrl());
        if (asset.getThumbnailUrl() != null && !asset.getThumbnailUrl().equals(asset.getAssetUrl())) {
            deleteStorageObjectQuietly(asset.getThumbnailUrl());
        }
        assetRepository.delete(asset);
        log.info("Deleted asset id={} from storage and database", asset.getId());
    }

    private void deleteStorageObjectQuietly(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) return;
        try {
            storageService.delete(objectKey);
            log.info("Deleted object from storage: {}", objectKey);
        } catch (Exception e) {
            log.warn("Failed to delete storage object {}: {}", objectKey, e.getMessage());
        }
    }
}
