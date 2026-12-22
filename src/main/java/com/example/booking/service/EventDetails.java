package com.example.booking.service;

import java.time.LocalDateTime;

import com.example.booking.entity.Event;

public record EventDetails(Long eventId, String name, String venue, LocalDateTime startsAt) {

	static EventDetails of(Event event) {
		return new EventDetails(event.getId(), event.getName(), event.getVenue(), event.getStartsAt());
	}

}
