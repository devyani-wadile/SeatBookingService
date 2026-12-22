package com.example.booking.service;

/** Other customers held the same rows for too long. Nothing was changed, so the request can be tried again. */
public class BookingBusyException extends RuntimeException {

	public BookingBusyException(Throwable cause) {
		super("The booking could not be completed because the seats are in high demand. Please try again", cause);
	}

}
