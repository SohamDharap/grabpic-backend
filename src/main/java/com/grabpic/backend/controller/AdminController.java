package com.grabpic.backend.controller;

import com.grabpic.backend.dto.request.AssignEventPhotographersDto;
import com.grabpic.backend.dto.request.CreatePhotographerDto;
import com.grabpic.backend.dto.response.EventPhotographersResponseDto;
import com.grabpic.backend.dto.response.EventResponseDto;
import com.grabpic.backend.dto.response.PhotographerResponseDto;
import com.grabpic.backend.service.AdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
@Slf4j
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @PostMapping("/photographers")
    public ResponseEntity<PhotographerResponseDto> createPhotographer(
            @Valid @RequestBody CreatePhotographerDto request) {
        log.info("Creating photographer");
        PhotographerResponseDto response = adminService.createPhotographer(request);
        log.info("Photographer created successfully with ID: {}", response.getId());
        return ResponseEntity.ok(response);
    }

    @PutMapping("/photographers/{photographerId}/activate")
    public ResponseEntity<PhotographerResponseDto> activatePhotographer(
            @PathVariable Long photographerId) {
        log.info("Activating photographer: {}", photographerId);
        PhotographerResponseDto response = adminService.activatePhotographer(photographerId);
        log.info("Photographer activated: {}", photographerId);
        return ResponseEntity.ok(response);
    }

    @PutMapping("/photographers/{photographerId}/deactivate")
    public ResponseEntity<PhotographerResponseDto> deactivatePhotographer(
            @PathVariable Long photographerId) {
        log.info("Deactivating photographer: {}", photographerId);
        PhotographerResponseDto response = adminService.deactivatePhotographer(photographerId);
        log.info("Photographer deactivated: {}", photographerId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/photographers")
    public ResponseEntity<List<PhotographerResponseDto>> getAllPhotographers(
            @RequestParam(value = "active", required = false) Boolean active) {
        log.info("Fetching photographers (active={})", active);
        List<PhotographerResponseDto> photographers = adminService.getAllPhotographers(active);
        log.info("Found {} photographers", photographers.size());
        return ResponseEntity.ok(photographers);
    }

    // ── Event & Multi-Photographer Assignment Endpoints ───────────────────────

    @GetMapping("/events")
    public ResponseEntity<List<EventResponseDto>> getAllEvents() {
        log.info("Admin fetching all active main events");
        return ResponseEntity.ok(adminService.getAllEvents());
    }

    @PostMapping("/events/{eventId}/photographers")
    public ResponseEntity<EventPhotographersResponseDto> assignPhotographersToEvent(
            @PathVariable Long eventId,
            @Valid @RequestBody AssignEventPhotographersDto request,
            @RequestAttribute("userId") Long adminId) {
        log.info("Admin id={} assigning {} photographer(s) to eventId={}",
                adminId, request.getPhotographerIds().size(), eventId);
        return ResponseEntity.ok(adminService.assignPhotographersToEvent(eventId, request, adminId));
    }

    @GetMapping("/events/{eventId}/photographers")
    public ResponseEntity<EventPhotographersResponseDto> getEventPhotographers(
            @PathVariable Long eventId) {
        log.info("Admin fetching photographers assigned to eventId={}", eventId);
        return ResponseEntity.ok(adminService.getEventPhotographers(eventId));
    }

    @DeleteMapping("/events/{eventId}/photographers/{photographerId}")
    public ResponseEntity<EventPhotographersResponseDto> removePhotographerFromEvent(
            @PathVariable Long eventId,
            @PathVariable Long photographerId) {
        log.info("Admin removing photographerId={} from eventId={}", photographerId, eventId);
        return ResponseEntity.ok(adminService.removePhotographerFromEvent(eventId, photographerId));
    }

    @GetMapping("/photographers/{photographerId}/events")
    public ResponseEntity<List<EventResponseDto>> getEventsForPhotographer(
            @PathVariable Long photographerId) {
        log.info("Admin fetching events for photographerId={}", photographerId);
        return ResponseEntity.ok(adminService.getEventsForPhotographer(photographerId));
    }
}
