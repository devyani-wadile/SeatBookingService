package com.example.booking.entity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

@Entity
@Table(name = "bookings")
public class Booking {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "event_id", nullable = false, updatable = false)
	private Event event;

	@Column(nullable = false, length = 200)
	private String customerName;

	@Column(nullable = false, length = 254)
	private String customerEmail;

	// The column is VARCHAR; Hibernate would otherwise use a MySQL ENUM.
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 20)
	private BookingStatus status = BookingStatus.CONFIRMED;

	// NULL only for bookings made before codes existed.
	@Column(updatable = false, length = 64)
	private String cancellationCodeHash;

	@CreationTimestamp
	@Column(nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@OneToMany(mappedBy = "booking", cascade = CascadeType.PERSIST)
	private List<BookingSeat> seats = new ArrayList<>();

	protected Booking() {
	}

	public Booking(Event event, String customerName, String customerEmail, String cancellationCodeHash) {
		this.event = event;
		this.customerName = customerName;
		this.customerEmail = customerEmail;
		this.cancellationCodeHash = cancellationCodeHash;
	}

	/** Adds a seat at its current price. The database rejects seats that are taken or belong to another event. */
	public void addSeat(Seat seat) {
		if (status == BookingStatus.CANCELLED) {
			throw new IllegalStateException("Cannot add a seat to a cancelled booking");
		}
		seats.add(new BookingSeat(this, seat));
	}

	/** Cancels the booking and frees all its seats. Call inside a transaction. */
	public void cancel() {
		status = BookingStatus.CANCELLED;
		seats.forEach(BookingSeat::release);
	}

	public Long getId() {
		return id;
	}

	public Event getEvent() {
		return event;
	}

	public String getCustomerName() {
		return customerName;
	}

	public String getCustomerEmail() {
		return customerEmail;
	}

	public BookingStatus getStatus() {
		return status;
	}

	public String getCancellationCodeHash() {
		return cancellationCodeHash;
	}

	public LocalDateTime getCreatedAt() {
		return createdAt;
	}

	public List<BookingSeat> getSeats() {
		return Collections.unmodifiableList(seats);
	}

}
