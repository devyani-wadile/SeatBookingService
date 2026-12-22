package com.example.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.example.booking.entity.Booking;
import com.example.booking.entity.BookingStatus;
import com.example.booking.entity.Event;
import com.example.booking.entity.Seat;
import com.example.booking.repository.BookingRepository;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.SeatRepository;

import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;

/** Each test is rolled back, so no rows are kept. */
@SpringBootTest
@Transactional
class BookingServiceTests {

	private static final String EMAIL = "customer@example.com";

	@Autowired
	private BookingService service;

	@Autowired
	private EventRepository events;

	@Autowired
	private SeatRepository seats;

	@Autowired
	private BookingRepository bookings;

	@Autowired
	private EntityManager entityManager;

	private Event event;

	private Seat a1;

	private Seat a2;

	@BeforeEach
	void createEventWithTwoSeats() {
		event = events.save(new Event("Concert", "Main Hall", LocalDateTime.now().plusDays(1)));
		a1 = seats.save(new Seat(event, "A", 1, new BigDecimal("75.50")));
		a2 = seats.save(new Seat(event, "A", 2, new BigDecimal("50.00")));
	}

	@Test
	void booksSeats() {
		Long id = book(event, a2.getId(), a1.getId()).bookingId();
		entityManager.clear();

		Booking booking = bookings.findById(id).orElseThrow();
		assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(booking.getCustomerEmail()).isEqualTo(EMAIL);
		assertThat(booking.getSeats()).hasSize(2);
		assertThat(seats.findAvailableByEventId(event.getId())).isEmpty();
	}

	@Test
	void countsARepeatedSeatOnce() {
		Long id = book(event, a1.getId(), a1.getId()).bookingId();

		assertThat(bookings.findById(id).orElseThrow().getSeats()).hasSize(1);
	}

	@Test
	void rejectsSeatThatIsAlreadyBooked() {
		book(event, a1.getId());

		assertThatThrownBy(() -> book(event, a1.getId(), a2.getId())).isInstanceOf(SeatUnavailableException.class);
	}

	@Test
	void rejectsUnknownEventAndUnknownSeat() {
		assertThatThrownBy(() -> service.book(new BookingRequest(-1L, "Customer", EMAIL, List.of(a1.getId()))))
			.isInstanceOf(NotFoundException.class)
			.hasMessage("Event -1 not found");
		assertThatThrownBy(() -> book(event, a1.getId(), -1L)).isInstanceOf(NotFoundException.class)
			.hasMessageContaining("Seats [-1] not found");
	}

	@Test
	void rejectsSeatFromAnotherEvent() {
		Event other = events.save(new Event("Play", "Theatre", LocalDateTime.now().plusDays(2)));

		assertThatThrownBy(() -> book(other, a1.getId())).isInstanceOf(NotFoundException.class);
	}

	@Test
	void rejectsEventThatHasStarted() {
		event.setStartsAt(LocalDateTime.now().minusMinutes(1));

		assertThatThrownBy(() -> book(event, a1.getId())).isInstanceOf(EventClosedException.class);
	}

	@Test
	void rejectsInvalidRequest() {
		assertThatThrownBy(() -> service.book(new BookingRequest(event.getId(), " ", "not-an-email", List.of())))
			.isInstanceOfSatisfying(ConstraintViolationException.class,
					ex -> assertThat(ex.getConstraintViolations()).hasSize(3));
	}

	@Test
	void cancelFreesSeatsAndCanBeRepeated() {
		BookingConfirmation confirmation = book(event, a1.getId());
		Long id = confirmation.bookingId();
		entityManager.clear();

		service.cancel(id, confirmation.cancellationCode());
		service.cancel(id, confirmation.cancellationCode());
		entityManager.flush();
		entityManager.clear();

		assertThat(bookings.findById(id).orElseThrow().getStatus()).isEqualTo(BookingStatus.CANCELLED);
		assertThat(seats.findAvailableByEventId(event.getId())).hasSize(2);
		assertThat(book(event, a1.getId()).bookingId()).isNotEqualTo(id);
	}

	@Test
	void rejectsCancellingUnknownBooking() {
		assertThatThrownBy(() -> service.cancel(-1L, "any code")).isInstanceOf(NotFoundException.class);
	}

	@Test
	void onlyTheCustomerWhoBookedCanCancel() {
		BookingConfirmation mine = book(event, a1.getId());
		BookingConfirmation theirs = book(event, a2.getId());

		for (String code : new String[] { theirs.cancellationCode(), "wrong", "", null }) {
			assertThatThrownBy(() -> service.cancel(mine.bookingId(), code)).isInstanceOf(NotFoundException.class);
		}

		assertThat(status(mine)).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(seats.findAvailableByEventId(event.getId())).isEmpty();
	}

	@Test
	void storesOnlyAHashOfTheCancellationCode() {
		BookingConfirmation confirmation = book(event, a1.getId());

		assertThat(bookings.findById(confirmation.bookingId()).orElseThrow().getCancellationCodeHash()).hasSize(64)
			.doesNotContain(confirmation.cancellationCode());
		assertThat(confirmation.toString()).doesNotContain(confirmation.cancellationCode());
	}

	@Test
	void bookingWithoutACodeCannotBeCancelled() {
		Long id = bookings.saveAndFlush(new Booking(event, "Customer", EMAIL, null)).getId();

		assertThatThrownBy(() -> service.cancel(id, null)).isInstanceOf(NotFoundException.class);
		assertThatThrownBy(() -> service.cancel(id, "")).isInstanceOf(NotFoundException.class);
	}

	@Test
	void rejectsCancellingAfterEventHasStarted() {
		BookingConfirmation confirmation = book(event, a1.getId());
		event.setStartsAt(LocalDateTime.now().minusMinutes(1));

		assertThatThrownBy(() -> service.cancel(confirmation.bookingId(), confirmation.cancellationCode()))
			.isInstanceOf(EventClosedException.class);

		assertThat(status(confirmation)).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(seats.findAvailableByEventId(event.getId())).containsExactly(a2);
	}

	@Test
	void repeatingACancellationSucceedsAfterEventHasStarted() {
		BookingConfirmation confirmation = book(event, a1.getId());
		service.cancel(confirmation.bookingId(), confirmation.cancellationCode());
		event.setStartsAt(LocalDateTime.now().minusMinutes(1));

		service.cancel(confirmation.bookingId(), confirmation.cancellationCode());

		assertThat(status(confirmation)).isEqualTo(BookingStatus.CANCELLED);
	}

	@Test
	void wrongCodeIsRejectedEvenIfAlreadyCancelled() {
		BookingConfirmation confirmation = book(event, a1.getId());
		service.cancel(confirmation.bookingId(), confirmation.cancellationCode());

		assertThatThrownBy(() -> service.cancel(confirmation.bookingId(), "wrong"))
			.isInstanceOf(NotFoundException.class);
	}

	@Test
	void wrongCodeDoesNotRevealThatTheBookingExists() {
		Long id = book(event, a1.getId()).bookingId();

		assertThatThrownBy(() -> service.cancel(id, "wrong")).isInstanceOf(NotFoundException.class)
			.hasMessage("No booking " + id + " with that cancellation code");
		assertThatThrownBy(() -> service.cancel(-1L, "wrong")).isInstanceOf(NotFoundException.class)
			.hasMessage("No booking -1 with that cancellation code");
	}

	@Test
	void showsBookingToTheCustomerWhoMadeIt() {
		BookingConfirmation confirmation = book(event, a2.getId(), a1.getId());
		a1.setPrice(new BigDecimal("99.00"));
		entityManager.flush();
		entityManager.clear();

		BookingDetails details = service.get(confirmation.bookingId(), confirmation.cancellationCode());

		assertThat(details.bookingId()).isEqualTo(confirmation.bookingId());
		assertThat(details.status()).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(details.event().eventId()).isEqualTo(event.getId());
		assertThat(details.customerName()).isEqualTo("Customer");
		assertThat(details.customerEmail()).isEqualTo(EMAIL);
		assertThat(details.createdAt()).isNotNull();
		assertThat(details.seats()).containsExactly(
				new BookingDetails.BookedSeat(a1.getId(), "A", 1, new BigDecimal("75.50")),
				new BookingDetails.BookedSeat(a2.getId(), "A", 2, new BigDecimal("50.00")));
	}

	@Test
	void showsCancelledBookingWithTheSeatsItHad() {
		BookingConfirmation confirmation = book(event, a1.getId());
		service.cancel(confirmation.bookingId(), confirmation.cancellationCode());
		entityManager.clear();

		BookingDetails details = service.get(confirmation.bookingId(), confirmation.cancellationCode());

		assertThat(details.status()).isEqualTo(BookingStatus.CANCELLED);
		assertThat(details.seats()).hasSize(1);
	}

	@Test
	void hidesBookingWithoutTheRightCode() {
		BookingConfirmation mine = book(event, a1.getId());
		BookingConfirmation theirs = book(event, a2.getId());

		for (String code : new String[] { theirs.cancellationCode(), "wrong", "", null }) {
			assertThatThrownBy(() -> service.get(mine.bookingId(), code)).isInstanceOf(NotFoundException.class)
				.hasMessage("No booking " + mine.bookingId() + " with that cancellation code");
		}
		assertThatThrownBy(() -> service.get(-1L, "wrong")).isInstanceOf(NotFoundException.class)
			.hasMessage("No booking -1 with that cancellation code");
	}

	private BookingStatus status(BookingConfirmation confirmation) {
		return bookings.findById(confirmation.bookingId()).orElseThrow().getStatus();
	}

	private BookingConfirmation book(Event target, Long... seatIds) {
		return service.book(new BookingRequest(target.getId(), "Customer", EMAIL, List.of(seatIds)));
	}

}
