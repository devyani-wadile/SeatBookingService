package com.example.booking.service;

/** A new booking. The cancellation code cannot be recovered later, so the customer must keep it. */
public record BookingConfirmation(Long bookingId, String cancellationCode) {

	/** Leaves out the code, to keep it out of logs. */
	@Override
	public String toString() {
		return "BookingConfirmation[bookingId=" + bookingId + "]";
	}

}
