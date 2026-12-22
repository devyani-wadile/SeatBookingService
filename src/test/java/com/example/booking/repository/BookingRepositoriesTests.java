package com.example.booking.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;

import com.example.booking.entity.Booking;
import com.example.booking.entity.BookingSeat;
import com.example.booking.entity.BookingStatus;
import com.example.booking.entity.Event;
import com.example.booking.entity.Seat;

/** Runs against the configured MySQL database. Each test is rolled back, so no rows are kept. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class BookingRepositoriesTests {

	@Autowired
	private EventRepository events;

	@Autowired
	private SeatRepository seats;

	@Autowired
	private BookingRepository bookings;

	@Autowired
	private BookingSeatRepository bookingSeats;

	@Autowired
	private TestEntityManager entityManager;

	private Event event;

	private Seat a1;

	private Seat a2;

	@BeforeEach
	void createEventWithTwoSeats() {
		event = events.save(new Event("Concert", "Main Hall", LocalDateTime.of(2030, 1, 1, 19, 30)));
		a2 = seats.save(new Seat(event, "A", 2, new BigDecimal("50.00")));
		a1 = seats.save(new Seat(event, "A", 1, new BigDecimal("75.50")));
	}

	@Test
	void savesAndReloadsBookingWithItsSeats() {
		Long id = book("saved@example.com", a1, a2).getId();
		entityManager.clear();

		Booking found = bookings.findById(id).orElseThrow();

		assertThat(found.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(found.getCreatedAt()).isNotNull();
		assertThat(found.getEvent().getStartsAt()).isEqualTo(LocalDateTime.of(2030, 1, 1, 19, 30));
		assertThat(found.getSeats()).hasSize(2).allMatch(BookingSeat::isActive);
		assertThat(found.getSeats()).extracting(BookingSeat::getPricePaid)
			.containsExactlyInAnyOrder(new BigDecimal("75.50"), new BigDecimal("50.00"));
	}

	@Test
	void findsSeatsInOrderAndLeavesOutBookedOnes() {
		book("order@example.com", a1);

		assertThat(seats.findByEventIdOrderByRowLabelAscSeatNumberAsc(event.getId())).containsExactly(a1, a2);
		assertThat(seats.findAvailableByEventId(event.getId())).containsExactly(a2);
		assertThat(bookingSeats.existsBySeatIdAndActiveTrue(a1.getId())).isTrue();
		assertThat(bookingSeats.existsBySeatIdAndActiveTrue(a2.getId())).isFalse();
	}

	@Test
	void findsBookingsByCustomerEmail() {
		Booking booking = book("finder@example.com", a1);
		book("other@example.com", a2);

		assertThat(bookings.findByCustomerEmailOrderByCreatedAtDesc("finder@example.com")).containsExactly(booking);
	}

	@Test
	void pagesThroughEventsInOrder() {
		// So far ahead that no other events in the database get in the way.
		LocalDateTime start = LocalDateTime.of(9000, 1, 1, 0, 0);
		Event last = events.save(new Event("Last", "Hall", start.plusDays(2)));
		Event tied1 = events.save(new Event("Tied 1", "Hall", start.plusDays(1)));
		Event tied2 = events.save(new Event("Tied 2", "Hall", start.plusDays(1)));
		events.save(new Event("Too early", "Hall", start));

		Slice<Event> first = events.findByStartsAtAfterOrderByStartsAtAscIdAsc(start, PageRequest.of(0, 2));
		Slice<Event> second = events.findByStartsAtAfterOrderByStartsAtAscIdAsc(start, PageRequest.of(1, 2));

		assertThat(first.getContent()).containsExactly(tied1, tied2);
		assertThat(first.hasNext()).isTrue();
		assertThat(second.getContent()).containsExactly(last);
		assertThat(second.hasNext()).isFalse();
	}

	@Test
	void findsNewestBookingFirst() {
		Long newer = book("finder@example.com", a1).getId();
		Long older = book("finder@example.com", a2).getId();
		entityManager.getEntityManager()
			.createNativeQuery("UPDATE bookings SET created_at = created_at - INTERVAL 1 DAY WHERE id = ?1")
			.setParameter(1, older)
			.executeUpdate();
		entityManager.clear();

		assertThat(bookings.findByCustomerEmailOrderByCreatedAtDesc("finder@example.com")).extracting(Booking::getId)
			.containsExactly(newer, older);
	}

	@Test
	void keepsThePricePaidWhenTheSeatPriceChanges() {
		Long id = book("price@example.com", a1).getId();
		a1.setPrice(new BigDecimal("99.00"));
		entityManager.flush();
		entityManager.clear();

		assertThat(seats.findById(a1.getId()).orElseThrow().getPrice()).isEqualByComparingTo("99.00");
		assertThat(bookings.findById(id).orElseThrow().getSeats()).extracting(BookingSeat::getPricePaid)
			.containsExactly(new BigDecimal("75.50"));
	}

	@Test
	void rejectsDoubleBooking() {
		book("first@example.com", a1);

		assertThatThrownBy(() -> book("second@example.com", a1)).isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("uk_booking_seats_active_seat");
	}

	@Test
	void rejectsSeatFromAnotherEvent() {
		Event other = events.save(new Event("Play", "Theatre", LocalDateTime.of(2030, 2, 1, 18, 0)));
		Seat otherSeat = seats.save(new Seat(other, "A", 1, BigDecimal.TEN));

		assertThatThrownBy(() -> book("wrong@example.com", otherSeat))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("fk_booking_seats_seat");
	}

	@Test
	void cancellingFreesTheSeatAndKeepsTheHistory() {
		Long cancelledId = book("cancel@example.com", a1).getId();
		entityManager.clear();

		bookings.findById(cancelledId).orElseThrow().cancel();
		bookings.flush();
		assertThat(seats.findAvailableByEventId(event.getId())).hasSize(2);

		book("rebook@example.com", a1);
		entityManager.clear();

		Booking cancelled = bookings.findById(cancelledId).orElseThrow();
		assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);
		assertThat(cancelled.getSeats()).hasSize(1).noneMatch(BookingSeat::isActive);
		assertThat(bookingSeats.existsBySeatIdAndActiveTrue(a1.getId())).isTrue();
	}

	private Booking book(String email, Seat... chosen) {
		Booking booking = new Booking(event, "Test Customer", email, null);
		for (Seat seat : chosen) {
			booking.addSeat(seat);
		}
		return bookings.saveAndFlush(booking);
	}

}
