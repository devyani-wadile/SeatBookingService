package com.example.booking.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.booking.service.EventDetails;
import com.example.booking.service.EventPage;
import com.example.booking.service.EventService;
import com.example.booking.service.SeatDetails;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@RestController
@RequestMapping("/api/events")
public class EventController {

	private final EventService service;

	public EventController(EventService service) {
		this.service = service;
	}

	/** Pages are counted from 0. */
	@GetMapping
	public EventPage upcoming(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return service.upcoming(page, size);
	}

	@GetMapping("/{eventId}")
	public EventDetails get(@PathVariable Long eventId) {
		return service.get(eventId);
	}

	@GetMapping("/{eventId}/available-seats")
	public List<SeatDetails> availableSeats(@PathVariable Long eventId) {
		return service.availableSeats(eventId);
	}

}
