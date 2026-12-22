package com.example.booking.service;

import java.util.List;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BookingRequest(
		@NotNull Long eventId,
		@NotBlank @Size(max = 200) String customerName,
		@NotBlank @Email @Size(max = 254) String customerEmail,
		@NotEmpty @Size(max = BookingRequest.MAX_SEATS) List<@NotNull Long> seatIds) {

	/** Stops one customer from holding, and locking, a whole event. */
	public static final int MAX_SEATS = 10;

}
