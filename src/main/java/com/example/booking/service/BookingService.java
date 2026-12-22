package com.example.booking.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import com.example.booking.entity.Booking;
import com.example.booking.entity.BookingStatus;
import com.example.booking.entity.Event;
import com.example.booking.entity.Seat;
import com.example.booking.repository.BookingRepository;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.SeatRepository;

import jakarta.validation.Valid;

@Service
@Validated
public class BookingService {

	private static final String ACTIVE_SEAT_KEY = "uk_booking_seats_active_seat";

	private final EventRepository events;

	private final SeatRepository seats;

	private final BookingRepository bookings;

	public BookingService(EventRepository events, SeatRepository seats, BookingRepository bookings) {
		this.events = events;
		this.seats = seats;
		this.bookings = bookings;
	}

	/**
	 * Books all the requested seats, or none of them.
	 * @return the new booking's id and the code needed to cancel it
	 */
	@Transactional
	public BookingConfirmation book(@Valid BookingRequest request) {
		try {
			Set<Long> wanted = new TreeSet<>(request.seatIds());
			List<Seat> locked = seats.findAllByIdForUpdate(wanted);
			// Read the event only now: it may have started or been moved while we waited for the seats.
			Event event = requireNotStarted(request.eventId());
			requireSeatsOfEvent(event, wanted, locked);

			String code = CancellationCode.generate();
			Booking booking = new Booking(event, request.customerName(), request.customerEmail(),
					CancellationCode.hash(code));
			locked.forEach(booking::addSeat);
			return new BookingConfirmation(bookings.saveAndFlush(booking).getId(), code);
		}
		catch (DataIntegrityViolationException ex) {
			// The unique key is what decides whether a seat is free, so there is no check to race against.
			if (String.valueOf(ex.getMessage()).contains(ACTIVE_SEAT_KEY)) {
				throw new SeatUnavailableException(ex);
			}
			throw ex;
		}
		catch (PessimisticLockingFailureException ex) {
			throw new BookingBusyException(ex);
		}
	}

	/**
	 * Shows the booking to the customer who made it.
	 * @param cancellationCode the code from {@link #book}, needed because the booking holds personal details
	 */
	@Transactional(readOnly = true)
	public BookingDetails get(Long bookingId, String cancellationCode) {
		return BookingDetails.of(requireCode(bookings.findWithDetailsById(bookingId), bookingId, cancellationCode));
	}

	/**
	 * Cancels the booking and frees its seats, unless the event has started. Cancelling twice has no further effect.
	 * @param cancellationCode the code from {@link #book}, which proves that the caller made the booking
	 */
	@Transactional
	public void cancel(Long bookingId, String cancellationCode) {
		Booking booking = requireCode(bookings.findById(bookingId), bookingId, cancellationCode);
		if (booking.getStatus() == BookingStatus.CANCELLED) {
			return;
		}
		try {
			// Take the same locks as book(), or releasing a seat can deadlock with someone trying to book it.
			seats.findAllByIdForUpdate(booking.getSeats().stream().map(held -> held.getSeat().getId()).toList());
			requireNotStarted(booking.getEvent().getId());
			booking.cancel();
			// Flush here, not at commit, so that a lock failure can be translated.
			bookings.flush();
		}
		catch (PessimisticLockingFailureException ex) {
			throw new BookingBusyException(ex);
		}
	}

	/** One answer for both cases, so that a wrong code does not reveal which bookings exist. */
	private static Booking requireCode(Optional<Booking> booking, Long bookingId, String cancellationCode) {
		return booking.filter(found -> CancellationCode.matches(cancellationCode, found.getCancellationCodeHash()))
			.orElseThrow(() -> new NotFoundException("No booking " + bookingId + " with that cancellation code"));
	}

	/** Call after locking the seats, so that the answer is not out of date. */
	private Event requireNotStarted(Long eventId) {
		Event event = events.findByIdForShare(eventId)
			.orElseThrow(() -> new NotFoundException("Event " + eventId + " not found"));
		if (!event.getStartsAt().isAfter(LocalDateTime.now())) {
			throw new EventClosedException(eventId);
		}
		return event;
	}

	private static void requireSeatsOfEvent(Event event, Set<Long> wanted, List<Seat> found) {
		Set<Long> missing = new TreeSet<>(wanted);
		found.stream()
			.filter(seat -> seat.getEvent().getId().equals(event.getId()))
			.forEach(seat -> missing.remove(seat.getId()));
		if (!missing.isEmpty()) {
			throw new NotFoundException("Seats " + missing + " not found for event " + event.getId());
		}
	}

}
