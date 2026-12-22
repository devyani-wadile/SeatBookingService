package com.example.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.example.booking.entity.Event;
import com.example.booking.entity.Seat;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.SeatRepository;

/** Each test is rolled back, so no rows are kept. */
@SpringBootTest
@Transactional
class EventServiceTests {

	@Autowired
	private EventService service;

	@Autowired
	private BookingService bookingService;

	@Autowired
	private EventRepository events;

	@Autowired
	private SeatRepository seats;

	@Test
	void listsOnlyUpcomingEventsSoonestFirst() {
		Long later = event(LocalDateTime.now().plusDays(2));
		Long sooner = event(LocalDateTime.now().plusDays(1));
		Long started = event(LocalDateTime.now().minusMinutes(1));

		// The database may hold other events too.
		assertThat(allUpcoming()).containsSubsequence(sooner, later).doesNotContain(started);
	}

	@Test
	void showsEventEvenAfterItHasStarted() {
		Long id = event(LocalDateTime.now().minusMinutes(1));

		assertThat(service.get(id).name()).isEqualTo("Concert");
	}

	@Test
	void listsOnlySeatsThatAreFree() {
		Long id = event(LocalDateTime.now().plusDays(1));
		Long a2 = seat(id, 2);
		Long a1 = seat(id, 1);
		Long a3 = seat(id, 3);
		seat(event(LocalDateTime.now().plusDays(1)), 1);
		bookingService.book(new BookingRequest(id, "Customer", "customer@example.com", List.of(a2)));

		assertThat(service.availableSeats(id)).extracting(SeatDetails::seatId).containsExactly(a1, a3);
	}

	@Test
	void hasNoAvailableSeatsAfterEventHasStarted() {
		Long id = event(LocalDateTime.now().minusMinutes(1));
		seat(id, 1);

		assertThat(service.availableSeats(id)).isEmpty();
	}

	@Test
	void rejectsUnknownEvent() {
		assertThatThrownBy(() -> service.get(-1L)).isInstanceOf(NotFoundException.class)
			.hasMessage("Event -1 not found");
		assertThatThrownBy(() -> service.availableSeats(-1L)).isInstanceOf(NotFoundException.class)
			.hasMessage("Event -1 not found");
	}

	private List<Long> allUpcoming() {
		List<Long> ids = new ArrayList<>();
		EventPage page;
		int number = 0;
		do {
			page = service.upcoming(number++, 100);
			page.events().forEach(event -> ids.add(event.eventId()));
		}
		while (page.hasMore());
		return ids;
	}

	private Long event(LocalDateTime startsAt) {
		return events.save(new Event("Concert", "Main Hall", startsAt)).getId();
	}

	private Long seat(Long eventId, int number) {
		return seats.save(new Seat(events.getReferenceById(eventId), "A", number, BigDecimal.TEN)).getId();
	}

}
