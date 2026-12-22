package com.example.booking.service;

/** At least one requested seat is already booked. */
public class SeatUnavailableException extends RuntimeException {

	public SeatUnavailableException(Throwable cause) {
		super("One or more of the selected seats are already booked", cause);
	}

}
