package com.grabpic.backend.repository;

import com.grabpic.backend.entity.EventPhotographer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EventPhotographerRepository extends JpaRepository<EventPhotographer, Long> {

    List<EventPhotographer> findByEventId(Long eventId);

    List<EventPhotographer> findByPhotographerId(Long photographerId);

    boolean existsByEventIdAndPhotographerId(Long eventId, Long photographerId);

    Optional<EventPhotographer> findByEventIdAndPhotographerId(Long eventId, Long photographerId);

    void deleteByEventIdAndPhotographerId(Long eventId, Long photographerId);

    void deleteByEventId(Long eventId);
}
