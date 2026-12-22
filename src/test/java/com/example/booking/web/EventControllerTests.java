package com.example.booking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.example.booking.service.EventDetails;
import com.example.booking.service.EventPage;
import com.example.booking.service.EventService;
import com.example.booking.service.NotFoundException;
import com.example.booking.service.SeatDetails;

/** Checks requests, status codes and response bodies, without a database. */
@WebMvcTest(EventController.class)
class EventControllerTests {

	private static final EventDetails EVENT = new EventDetails(1L, "Concert", "Main Hall",
			LocalDateTime.of(2030, 1, 1, 19, 30));

	private static final String EVENT_JSON = """
			{"eventId": 1, "name": "Concert", "venue": "Main Hall", "startsAt": "2030-01-01T19:30:00"}""";

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private EventService service;

	@Test
	void listsTheFirstPageByDefault() {
		given(service.upcoming(0, 20)).willReturn(new EventPage(List.of(EVENT), true));

		assertThat(get("/api/events")).hasStatus(HttpStatus.OK)
			.bodyJson()
			.isStrictlyEqualTo("{\"events\": [" + EVENT_JSON + "], \"hasMore\": true}");
	}

	@Test
	void listsTheRequestedPage() {
		given(service.upcoming(2, 100)).willReturn(new EventPage(List.of(), false));

		assertThat(get("/api/events?page=2&size=100")).hasStatus(HttpStatus.OK)
			.bodyJson()
			.isStrictlyEqualTo("{\"events\": [], \"hasMore\": false}");
	}

	@ParameterizedTest
	@CsvSource({ "page,-1", "page,10001", "size,0", "size,101" })
	void rejectsPageOutOfRangeAndNamesTheParameter(String name, String value) {
		MvcTestResult result = get("/api/events?" + name + "=" + value);

		assertProblem(result, HttpStatus.BAD_REQUEST);
		assertThat(result).bodyJson().extractingPath("$.errors").asMap().containsOnlyKeys(name);
		verifyNoInteractions(service);
	}

	@Test
	void showsEvent() {
		given(service.get(1L)).willReturn(EVENT);

		assertThat(get("/api/events/1")).hasStatus(HttpStatus.OK).bodyJson().isStrictlyEqualTo(EVENT_JSON);
	}

	@Test
	void listsAvailableSeats() {
		given(service.availableSeats(1L)).willReturn(List.of(new SeatDetails(10L, "A", 1, new BigDecimal("75.50"))));

		assertThat(get("/api/events/1/available-seats")).hasStatus(HttpStatus.OK).bodyJson().isStrictlyEqualTo("""
				[{"seatId": 10, "rowLabel": "A", "seatNumber": 1, "price": 75.50}]""");
	}

	@Test
	void reportsUnknownEvent() {
		given(service.get(1L)).willThrow(new NotFoundException("Event 1 not found"));
		given(service.availableSeats(1L)).willThrow(new NotFoundException("Event 1 not found"));

		assertProblem(get("/api/events/1"), HttpStatus.NOT_FOUND);
		assertProblem(get("/api/events/1/available-seats"), HttpStatus.NOT_FOUND);
	}

	@Test
	void rejectsMalformedRequests() {
		assertProblem(get("/api/events/abc"), HttpStatus.BAD_REQUEST);
		assertProblem(get("/api/events/abc/available-seats"), HttpStatus.BAD_REQUEST);
		assertProblem(get("/api/events?page=x"), HttpStatus.BAD_REQUEST);
		verifyNoInteractions(service);
	}

	private MvcTestResult get(String uri) {
		return mvc.get().uri(uri).exchange();
	}

	private static void assertProblem(MvcTestResult result, HttpStatus status) {
		assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
	}

}
