package com.example.booking.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.booking.entity.Seat;

import jakarta.persistence.LockModeType;

public interface SeatRepository extends JpaRepository<Seat, Long> {

	List<Seat> findByEventIdOrderByRowLabelAscSeatNumberAsc(Long eventId);

	/** Seats for the event that no active booking holds. */
	@Query("""
			select s from Seat s
			where s.event.id = :eventId
			  and not exists (select 1 from BookingSeat bs where bs.seat = s and bs.active = true)
			order by s.rowLabel, s.seatNumber
			""")
	List<Seat> findAvailableByEventId(@Param("eventId") Long eventId);

	/** Locks the seats in id order, so overlapping bookings wait for each other instead of deadlocking. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from Seat s where s.id in :ids order by s.id")
	List<Seat> findAllByIdForUpdate(@Param("ids") Collection<Long> ids);

}
