package com.example.booking.service;

import java.math.BigDecimal;

import com.example.booking.entity.Seat;

/** A seat on sale, at its current price. */
public record SeatDetails(Long seatId, String rowLabel, int seatNumber, BigDecimal price) {

	static SeatDetails of(Seat seat) {
		return new SeatDetails(seat.getId(), seat.getRowLabel(), seat.getSeatNumber(), seat.getPrice());
	}

}
