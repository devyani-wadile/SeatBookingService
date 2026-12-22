package com.example.booking.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.example.booking.entity.Booking;

public interface BookingRepository extends JpaRepository<Booking, Long> {

	List<Booking> findByCustomerEmailOrderByCreatedAtDesc(String customerEmail);

	/** Loads the event and seats in the same query. */
	@EntityGraph(attributePaths = { "event", "seats.seat" })
	Optional<Booking> findWithDetailsById(Long id);

}
