package com.example.booking.service;

/** The event has already started, so its bookings can no longer be made or cancelled. */
public class EventClosedException extends RuntimeException {

	public EventClosedException(Long eventId) {
		super("Event " + eventId + " has already started");
	}

}
