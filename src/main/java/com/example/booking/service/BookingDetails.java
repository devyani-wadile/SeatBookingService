package com.example.booking.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import com.example.booking.entity.Booking;
import com.example.booking.entity.BookingSeat;
import com.example.booking.entity.BookingStatus;

/** A booking as its customer sees it. A cancelled booking still lists the seats it had. */
public record BookingDetails(Long bookingId, BookingStatus status, EventDetails event, String customerName,
		String customerEmail, LocalDateTime createdAt, List<BookedSeat> seats) {

	/** A seat at the price the customer paid, which may differ from its current price. */
	public record BookedSeat(Long seatId, String rowLabel, int seatNumber, BigDecimal pricePaid) {

		private static BookedSeat of(BookingSeat held) {
			return new BookedSeat(held.getSeat().getId(), held.getSeat().getRowLabel(), held.getSeat().getSeatNumber(),
					held.getPricePaid());
		}

	}

	static BookingDetails of(Booking booking) {
		List<BookedSeat> seats = booking.getSeats()
			.stream()
			.map(BookedSeat::of)
			.sorted(Comparator.comparing(BookedSeat::rowLabel).thenComparing(BookedSeat::seatNumber))
			.toList();
		return new BookingDetails(booking.getId(), booking.getStatus(), EventDetails.of(booking.getEvent()),
				booking.getCustomerName(), booking.getCustomerEmail(), booking.getCreatedAt(), seats);
	}

}
