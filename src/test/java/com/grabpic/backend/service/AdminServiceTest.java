package com.grabpic.backend.service;

import com.grabpic.backend.dto.request.AssignEventPhotographersDto;
import com.grabpic.backend.dto.response.EventPhotographersResponseDto;
import com.grabpic.backend.dto.response.EventResponseDto;
import com.grabpic.backend.entity.EventDetails;
import com.grabpic.backend.entity.EventPhotographer;
import com.grabpic.backend.entity.UserDetails;
import com.grabpic.backend.enums.UserRole;
import com.grabpic.backend.exception.ResourceNotFoundException;
import com.grabpic.backend.repository.EventPhotographerRepository;
import com.grabpic.backend.repository.EventRepository;
import com.grabpic.backend.repository.UserRepository;
import com.grabpic.backend.service.impl.AdminServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private EventPhotographerRepository eventPhotographerRepository;

    private AdminServiceImpl adminService;

    private EventDetails mainEvent;
    private UserDetails primaryPhotographer;
    private UserDetails secondPhotographer;
    private UserDetails thirdPhotographer;

    @BeforeEach
    void setUp() {
        adminService = new AdminServiceImpl(userRepository, eventRepository, eventPhotographerRepository);

        mainEvent = EventDetails.builder()
                .id(1L)
                .name("Wedding Gala")
                .photographerId(10L)
                .isActive(true)
                .build();

        primaryPhotographer = UserDetails.builder()
                .id(10L).firstname("Primary").lastname("One").email("p1@test.com")
                .role(UserRole.PHOTOGRAPHER).isActive(true).build();

        secondPhotographer = UserDetails.builder()
                .id(20L).firstname("Second").lastname("Two").email("p2@test.com")
                .role(UserRole.PHOTOGRAPHER).isActive(true).build();

        thirdPhotographer = UserDetails.builder()
                .id(30L).firstname("Third").lastname("Three").email("p3@test.com")
                .role(UserRole.PHOTOGRAPHER).isActive(true).build();
    }

    @Test
    @DisplayName("assignPhotographersToEvent assigns multiple photographers and returns combined list")
    void testAssignPhotographersToEvent_Success() {
        when(eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(1L, true))
                .thenReturn(Optional.of(mainEvent));
        when(userRepository.findById(20L)).thenReturn(Optional.of(secondPhotographer));
        when(userRepository.findById(30L)).thenReturn(Optional.of(thirdPhotographer));
        when(eventPhotographerRepository.existsByEventIdAndPhotographerId(1L, 20L)).thenReturn(false);
        when(eventPhotographerRepository.existsByEventIdAndPhotographerId(1L, 30L)).thenReturn(false);

        when(eventPhotographerRepository.findByEventId(1L)).thenReturn(List.of(
                EventPhotographer.builder().eventId(1L).photographerId(20L).build(),
                EventPhotographer.builder().eventId(1L).photographerId(30L).build()
        ));
        when(userRepository.findAllById(any()))
                .thenReturn(List.of(primaryPhotographer, secondPhotographer, thirdPhotographer));

        AssignEventPhotographersDto request = AssignEventPhotographersDto.builder()
                .photographerIds(List.of(20L, 30L))
                .build();

        EventPhotographersResponseDto response = adminService.assignPhotographersToEvent(1L, request, 999L);

        assertEquals(1L, response.getEventId());
        assertEquals(10L, response.getPrimaryPhotographerId());
        assertEquals(3, response.getPhotographers().size());
        verify(eventPhotographerRepository, times(2)).save(any(EventPhotographer.class));
    }

    @Test
    @DisplayName("assignPhotographersToEvent rejects non-photographer user")
    void testAssignPhotographersToEvent_NonPhotographer_ThrowsIllegalArgumentException() {
        UserDetails adminUser = UserDetails.builder()
                .id(50L).role(UserRole.ADMIN).isActive(true).build();

        when(eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(1L, true))
                .thenReturn(Optional.of(mainEvent));
        when(userRepository.findById(50L)).thenReturn(Optional.of(adminUser));

        AssignEventPhotographersDto request = AssignEventPhotographersDto.builder()
                .photographerIds(List.of(50L))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> adminService.assignPhotographersToEvent(1L, request, 999L));
    }

    @Test
    @DisplayName("removePhotographerFromEvent removes assigned photographer")
    void testRemovePhotographerFromEvent_Success() {
        EventPhotographer assignment = EventPhotographer.builder()
                .id(5L).eventId(1L).photographerId(20L).build();

        when(eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(1L, true))
                .thenReturn(Optional.of(mainEvent));
        when(eventPhotographerRepository.findByEventIdAndPhotographerId(1L, 20L))
                .thenReturn(Optional.of(assignment));
        when(eventPhotographerRepository.findByEventId(1L)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(primaryPhotographer));

        EventPhotographersResponseDto response = adminService.removePhotographerFromEvent(1L, 20L);

        assertEquals(1, response.getPhotographers().size());
        verify(eventPhotographerRepository, times(1)).delete(assignment);
    }

    @Test
    @DisplayName("removePhotographerFromEvent prevents removing primary event owner")
    void testRemovePhotographerFromEvent_PrimaryOwner_ThrowsIllegalArgumentException() {
        when(eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(1L, true))
                .thenReturn(Optional.of(mainEvent));

        assertThrows(IllegalArgumentException.class,
                () -> adminService.removePhotographerFromEvent(1L, 10L));
    }

    @Test
    @DisplayName("getEventsForPhotographer returns both owned and assigned events")
    void testGetEventsForPhotographer_ReturnsOwnedAndAssigned() {
        EventDetails assignedEvent = EventDetails.builder()
                .id(2L).name("Reception").photographerId(99L).isActive(true).build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(secondPhotographer));
        when(eventRepository.findByPhotographerIdAndIsActiveAndParentEventIdIsNull(20L, true))
                .thenReturn(List.of());
        when(eventPhotographerRepository.findByPhotographerId(20L))
                .thenReturn(List.of(EventPhotographer.builder().eventId(2L).photographerId(20L).build()));
        when(eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(2L, true))
                .thenReturn(Optional.of(assignedEvent));

        List<EventResponseDto> events = adminService.getEventsForPhotographer(20L);

        assertEquals(1, events.size());
        assertEquals(2L, events.get(0).getId());
    }

    @Test
    @DisplayName("getEventPhotographers throws ResourceNotFoundException for unknown event")
    void testGetEventPhotographers_NotFound() {
        when(eventRepository.findByIdAndIsActiveAndParentEventIdIsNull(999L, true))
                .thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> adminService.getEventPhotographers(999L));
    }

    @Test
    @DisplayName("getAllPhotographers filters by active status when active param is provided")
    void testGetAllPhotographers_FilterByActive() {
        when(userRepository.findByRoleAndIsActive(UserRole.PHOTOGRAPHER, true))
                .thenReturn(List.of(primaryPhotographer, secondPhotographer));

        var activeList = adminService.getAllPhotographers(true);
        assertEquals(2, activeList.size());
        verify(userRepository, times(1)).findByRoleAndIsActive(UserRole.PHOTOGRAPHER, true);
        verify(userRepository, never()).findByRole(any());
    }
}
