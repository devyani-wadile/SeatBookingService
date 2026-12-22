package com.example.booking.entity;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** A seat within a booking. Created and released through {@link Booking}. */
@Entity
@Table(name = "booking_seats")
public class BookingSeat {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "booking_id", nullable = false, updatable = false)
	private Booking booking;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "seat_id", nullable = false, updatable = false)
	private Seat seat;

	// Repeated from the booking so the database can check that the seat is for the same event.
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "event_id", nullable = false, updatable = false)
	private Event event;

	@Column(nullable = false, updatable = false, precision = 10, scale = 2)
	private BigDecimal pricePaid;

	// TRUE while the seat is held, NULL once released. Never FALSE: the unique key relies on NULL.
	private Boolean active = true;

	protected BookingSeat() {
	}

	BookingSeat(Booking booking, Seat seat) {
		this.booking = booking;
		this.seat = seat;
		this.event = booking.getEvent();
		this.pricePaid = seat.getPrice();
	}

	void release() {
		active = null;
	}

	public Long getId() {
		return id;
	}

	public Booking getBooking() {
		return booking;
	}

	public Seat getSeat() {
		return seat;
	}

	public Event getEvent() {
		return event;
	}

	public BigDecimal getPricePaid() {
		return pricePaid;
	}

	public boolean isActive() {
		return Boolean.TRUE.equals(active);
	}

}
