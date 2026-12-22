package com.example.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.booking.entity.Event;
import com.example.booking.entity.Seat;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.SeatRepository;

/** Needs real commits, so it cannot be rolled back. It deletes only the rows of the event it created. */
@SpringBootTest
class BookingServiceConcurrencyTests {

	private static final int CUSTOMERS = 8;

	@Autowired
	private BookingService service;

	@Autowired
	private EventRepository events;

	@Autowired
	private SeatRepository seats;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	private final Map<Long, String> cancellationCodes = new ConcurrentHashMap<>();

	private Long eventId;

	private Long a1;

	private Long a2;

	private Long a3;

	@BeforeEach
	void createEventWithThreeSeats() {
		Event event = events.save(new Event("Concurrency test", "Test", LocalDateTime.now().plusDays(1)));
		eventId = event.getId();
		a1 = seats.save(new Seat(event, "A", 1, BigDecimal.TEN)).getId();
		a2 = seats.save(new Seat(event, "A", 2, BigDecimal.TEN)).getId();
		a3 = seats.save(new Seat(event, "A", 3, BigDecimal.TEN)).getId();
	}

	@AfterEach
	void deleteTestEvent() {
		for (String table : List.of("booking_seats", "bookings", "seats")) {
			jdbc.update("DELETE FROM " + table + " WHERE event_id = ?", eventId);
		}
		jdbc.update("DELETE FROM events WHERE id = ?", eventId);
	}

	@Test
	void onlyOneOfManySimultaneousBookingsWins() throws Exception {
		List<Callable<Long>> attempts = new ArrayList<>();
		for (int i = 0; i < CUSTOMERS; i++) {
			// Half ask for the seats in the opposite order, which would invite deadlocks.
			attempts.add(i % 2 == 0 ? () -> book(a1, a2) : () -> book(a2, a1));
		}

		assertOneWinner(race(attempts));
	}

	@Test
	void onlyOneOfSeveralPartlyOverlappingBookingsWins() throws Exception {
		assertOneWinner(race(List.of(() -> book(a1, a2), () -> book(a2, a3), () -> book(a3, a1))));
	}

	@Test
	void failedBookingLeavesNothingBehind() {
		book(a1);

		assertThatThrownBy(() -> book(a2, a1)).isInstanceOf(SeatUnavailableException.class);

		assertThat(count("bookings")).isEqualTo(1);
		assertThat(count("booking_seats")).isEqualTo(1);
		assertThat(book(a2)).isNotNull();
	}

	/** Without the seat locks, the waiting bookings deadlock when the cancellation commits. */
	@Test
	void cancellingWhileOthersBookTheSameSeats() throws Exception {
		Long held = book(a1, a2);
		for (int round = 0; round < 25; round++) {
			Long toCancel = held;
			List<Callable<Long>> tasks = new ArrayList<>();
			tasks.add(() -> cancel(toCancel));
			for (int i = 0; i < 4; i++) {
				tasks.add(() -> book(a1, a2));
			}

			List<Future<Long>> results = race(tasks);

			assertThat(results.getFirst().state()).isEqualTo(Future.State.SUCCESS);
			List<Future<Long>> attempts = results.subList(1, results.size());
			assertThat(failures(attempts)).allMatch(SeatUnavailableException.class::isInstance);
			List<Long> booked = successes(attempts);
			// None may win if they all ran before the cancellation.
			assertThat(booked).hasSizeLessThanOrEqualTo(1);
			assertThat(activeSeats()).isEqualTo(2 * booked.size());
			held = booked.isEmpty() ? book(a1, a2) : booked.getFirst();
		}
	}

	@Test
	void simultaneousCancellationsAllSucceed() throws Exception {
		Long id = book(a1, a2);

		List<Future<Long>> results = race(Collections.nCopies(4, () -> cancel(id)));

		assertThat(failures(results)).isEmpty();
		assertThat(activeSeats()).isZero();
		assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, id))
			.isEqualTo("CANCELLED");
		assertThat(book(a1, a2)).isNotEqualTo(id);
	}

	@Test
	void rejectsBookingWhenEventStartsWhileWaitingForSeat() throws Exception {
		jdbc.update("UPDATE events SET starts_at = ? WHERE id = ?", LocalDateTime.now().plusSeconds(1), eventId);

		assertEventClosedAfterWaiting(() -> book(a1), 1500, () -> {
		});
		assertThat(count("bookings")).isZero();
	}

	@Test
	void rejectsBookingWhenEventIsMovedWhileWaitingForSeat() throws Exception {
		assertEventClosedAfterWaiting(() -> book(a1), 500, this::moveEventToThePast);
		assertThat(count("bookings")).isZero();
	}

	@Test
	void rejectsCancellationWhenEventIsMovedWhileWaitingForSeat() throws Exception {
		Long id = book(a1);

		assertEventClosedAfterWaiting(() -> cancel(id), 500, this::moveEventToThePast);
		assertThat(activeSeats()).isEqualTo(1);
	}

	/** Uses the lock timeout from application.yaml. Also shows that cancelling waits for the seat locks. */
	@Test
	void reportsBusyWhenLocksAreHeldTooLong() throws Exception {
		Long id = book(a1);
		List<Future<Long>> results;
		try (Connection blocker = dataSource.getConnection()) {
			lock(blocker, "SELECT id FROM seats WHERE event_id = " + eventId);
			try {
				results = race(List.of(() -> book(a2), () -> cancel(id)));
			}
			finally {
				blocker.rollback();
			}
		}

		assertThat(failures(results)).hasSize(2).allMatch(BookingBusyException.class::isInstance);
		assertThat(count("bookings")).isEqualTo(1);
		assertThat(activeSeats()).isEqualTo(1);
		cancel(id);
		assertThat(book(a1, a2)).isNotNull();
	}

	private void assertEventClosedAfterWaiting(Callable<Long> action, long millis, Runnable whileWaiting)
			throws Exception {
		try (ExecutorService pool = Executors.newSingleThreadExecutor();
				Connection blocker = dataSource.getConnection()) {
			lock(blocker, "SELECT id FROM seats WHERE id = " + a1);
			Future<Long> attempt;
			try {
				attempt = pool.submit(action);
				Thread.sleep(millis);
				assertThat(attempt.isDone()).isFalse();
				whileWaiting.run();
			}
			finally {
				blocker.rollback();
			}
			assertThat(failures(List.of(attempt))).hasSize(1).allMatch(EventClosedException.class::isInstance);
		}
	}

	private void moveEventToThePast() {
		jdbc.update("UPDATE events SET starts_at = ? WHERE id = ?", LocalDateTime.now().minusMinutes(1), eventId);
	}

	private void lock(Connection connection, String select) throws Exception {
		connection.setAutoCommit(false);
		try (Statement statement = connection.createStatement()) {
			assertThat(statement.executeQuery(select + " FOR UPDATE").next()).isTrue();
		}
	}

	private void assertOneWinner(List<Future<Long>> results) {
		assertThat(successes(results)).hasSize(1);
		assertThat(failures(results)).hasSize(results.size() - 1).allMatch(SeatUnavailableException.class::isInstance);
		assertThat(count("bookings")).isEqualTo(1);
		assertThat(count("booking_seats")).isEqualTo(2);
	}

	/** Starts all the tasks together and waits for them to finish. */
	private static List<Future<Long>> race(List<Callable<Long>> tasks) throws InterruptedException {
		CyclicBarrier start = new CyclicBarrier(tasks.size());
		List<Callable<Long>> together = new ArrayList<>();
		for (Callable<Long> task : tasks) {
			together.add(() -> {
				start.await();
				return task.call();
			});
		}
		try (ExecutorService pool = Executors.newFixedThreadPool(tasks.size())) {
			return pool.invokeAll(together);
		}
	}

	private static List<Long> successes(List<Future<Long>> results) {
		return results.stream().filter(result -> outcome(result) == Future.State.SUCCESS).map(Future::resultNow).toList();
	}

	private static List<Throwable> failures(List<Future<Long>> results) {
		return results.stream()
			.filter(result -> outcome(result) == Future.State.FAILED)
			.map(Future::exceptionNow)
			.toList();
	}

	private static Future.State outcome(Future<Long> result) {
		try {
			result.get();
		}
		catch (Exception ex) {
			// The state says how it ended.
		}
		return result.state();
	}

	private Long book(Long... seatIds) {
		BookingConfirmation confirmation = service
			.book(new BookingRequest(eventId, "Customer", "customer@example.com", List.of(seatIds)));
		cancellationCodes.put(confirmation.bookingId(), confirmation.cancellationCode());
		return confirmation.bookingId();
	}

	private Long cancel(Long bookingId) {
		service.cancel(bookingId, cancellationCodes.get(bookingId));
		return bookingId;
	}

	private Integer activeSeats() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM booking_seats WHERE event_id = ? AND active", Integer.class,
				eventId);
	}

	private Integer count(String table) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE event_id = ?", Integer.class, eventId);
	}

}
