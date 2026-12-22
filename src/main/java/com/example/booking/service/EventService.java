package com.example.booking.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.booking.entity.Event;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.SeatRepository;

@Service
@Transactional(readOnly = true)
public class EventService {

	private final EventRepository events;

	private final SeatRepository seats;

	public EventService(EventRepository events, SeatRepository seats) {
		this.events = events;
		this.seats = seats;
	}

	/** Events that have not started, soonest first. */
	public EventPage upcoming(int page, int size) {
		Slice<Event> found = events.findByStartsAtAfterOrderByStartsAtAscIdAsc(LocalDateTime.now(),
				PageRequest.of(page, size));
		return new EventPage(found.map(EventDetails::of).getContent(), found.hasNext());
	}

	/** Also finds events that have started. */
	public EventDetails get(Long eventId) {
		return EventDetails.of(require(eventId));
	}

	/** Seats that can be booked now, so none once the event has started. Someone else may still book them first. */
	public List<SeatDetails> availableSeats(Long eventId) {
		if (!require(eventId).getStartsAt().isAfter(LocalDateTime.now())) {
			return List.of();
		}
		return seats.findAvailableByEventId(eventId).stream().map(SeatDetails::of).toList();
	}

	private Event require(Long eventId) {
		return events.findById(eventId).orElseThrow(() -> new NotFoundException("Event " + eventId + " not found"));
	}

}
