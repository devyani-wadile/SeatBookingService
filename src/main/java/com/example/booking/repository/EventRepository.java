package com.example.booking.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.booking.entity.Event;

import jakarta.persistence.LockModeType;

public interface EventRepository extends JpaRepository<Event, Long> {

	/** The id settles ties, so that pages do not repeat or skip events. */
	Slice<Event> findByStartsAtAfterOrderByStartsAtAscIdAsc(LocalDateTime time, Pageable page);

	/** Reads the latest event and stops it changing until commit. Bookings can share this lock. */
	@Lock(LockModeType.PESSIMISTIC_READ)
	@Query("select e from Event e where e.id = :id")
	Optional<Event> findByIdForShare(@Param("id") Long id);

}
