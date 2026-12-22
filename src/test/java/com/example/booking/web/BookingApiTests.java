package com.example.booking.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;

import com.example.booking.entity.Event;
import com.example.booking.entity.Seat;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.SeatRepository;
import com.jayway.jsonpath.JsonPath;

/** Runs the API against the real service and database. Rolled back, so no rows are kept. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BookingApiTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private EventRepository events;

	@Autowired
	private SeatRepository seats;

	@Test
	void booksThenCancelsOnlyWithTheRightCode() throws Exception {
		Event event = events.save(new Event("Concert", "Main Hall", LocalDateTime.now().plusDays(1)));
		Seat seat = seats.save(new Seat(event, "A", 1, BigDecimal.TEN));

		MvcTestResult booked = book(event.getId(), seat.getId());
		assertThat(booked).hasStatus(201);
		String body = booked.getResponse().getContentAsString();
		String cancelUri = "/api/bookings/" + JsonPath.read(body, "$.bookingId") + "/cancel";
		String code = JsonPath.read(body, "$.cancellationCode");
		assertThat(seats.findAvailableByEventId(event.getId())).isEmpty();

		assertThat(cancel(cancelUri, "wrong")).hasStatus(404);
		assertThat(seats.findAvailableByEventId(event.getId())).isEmpty();

		assertThat(cancel(cancelUri, code)).hasStatus(204);
		assertThat(seats.findAvailableByEventId(event.getId())).containsExactly(seat);
	}

	@Test
	void findsSeatThenBooksAndViewsIt() throws Exception {
		Event event = events.save(new Event("Concert", "Main Hall", LocalDateTime.now().plusDays(1)));
		seats.save(new Seat(event, "A", 1, BigDecimal.TEN));
		String eventUri = "/api/events/" + event.getId();
		assertThat(mvc.get().uri("/api/events")).hasStatus(200);
		assertThat(mvc.get().uri(eventUri)).hasStatus(200).bodyJson().extractingPath("$.name").isEqualTo("Concert");

		MvcTestResult available = mvc.get().uri(eventUri + "/available-seats").exchange();
		assertThat(available).hasStatus(200);
		Number seatId = JsonPath.read(available.getResponse().getContentAsString(), "$[0].seatId");
		String booked = book(event.getId(), seatId.longValue()).getResponse().getContentAsString();

		assertThat(mvc.get().uri(eventUri + "/available-seats")).bodyJson().isStrictlyEqualTo("[]");
		String bookingUri = "/api/bookings/" + JsonPath.read(booked, "$.bookingId");
		String code = JsonPath.read(booked, "$.cancellationCode");
		assertThat(mvc.get().uri(bookingUri).header("Cancellation-Code", code)).hasStatus(200)
			.bodyJson()
			.extractingPath("$.seats[0].seatId")
			.isEqualTo(seatId);
		assertThat(mvc.get().uri(bookingUri).header("Cancellation-Code", "wrong")).hasStatus(404);
	}

	@Test
	void rejectsSeatThatIsAlreadyBooked() {
		Event event = events.save(new Event("Concert", "Main Hall", LocalDateTime.now().plusDays(1)));
		Seat seat = seats.save(new Seat(event, "A", 1, BigDecimal.TEN));
		assertThat(book(event.getId(), seat.getId())).hasStatus(201);

		assertProblem(book(event.getId(), seat.getId()), 409, "One or more of the selected seats are already booked");
	}

	@Test
	void rejectsUnknownEventAndUnknownSeat() {
		Event event = events.save(new Event("Concert", "Main Hall", LocalDateTime.now().plusDays(1)));
		Seat seat = seats.save(new Seat(event, "A", 1, BigDecimal.TEN));

		assertProblem(book(-1L, seat.getId()), 404, "Event -1 not found");
		assertProblem(book(event.getId(), -1L), 404, "Seats [-1] not found for event " + event.getId());
	}

	@Test
	void rejectsEventThatHasStarted() {
		Event event = events.save(new Event("Concert", "Main Hall", LocalDateTime.now().minusMinutes(1)));
		Seat seat = seats.save(new Seat(event, "A", 1, BigDecimal.TEN));

		assertProblem(book(event.getId(), seat.getId()), 409, "Event " + event.getId() + " has already started");
	}

	private static void assertProblem(MvcTestResult result, int status, String detail) {
		assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(result).bodyJson().extractingPath("$.detail").isEqualTo(detail);
	}

	private MvcTestResult book(Long eventId, Long seatId) {
		return post("/api/bookings", """
				{"eventId": %d, "customerName": "Asha", "customerEmail": "asha@example.com", "seatIds": [%d]}"""
			.formatted(eventId, seatId));
	}

	private MvcTestResult cancel(String uri, String code) {
		return post(uri, "{\"cancellationCode\": \"" + code + "\"}");
	}

	private MvcTestResult post(String uri, String json) {
		return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
	}

}
