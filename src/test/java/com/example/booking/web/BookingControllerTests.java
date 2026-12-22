package com.example.booking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.example.booking.entity.BookingStatus;
import com.example.booking.service.BookingBusyException;
import com.example.booking.service.BookingConfirmation;
import com.example.booking.service.BookingDetails;
import com.example.booking.service.BookingRequest;
import com.example.booking.service.BookingService;
import com.example.booking.service.EventClosedException;
import com.example.booking.service.EventDetails;
import com.example.booking.service.NotFoundException;
import com.example.booking.service.SeatUnavailableException;

/** Checks requests, status codes and error bodies, without a database. */
@WebMvcTest(BookingController.class)
class BookingControllerTests {

	private static final String BOOKING = """
			{"eventId": 1, "customerName": "Asha", "customerEmail": "asha@example.com", "seatIds": [10, 11]}""";

	private static final String CANCELLATION = """
			{"cancellationCode": "secret"}""";

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private BookingService service;

	@Test
	void createsBooking() {
		given(service.book(new BookingRequest(1L, "Asha", "asha@example.com", List.of(10L, 11L))))
			.willReturn(new BookingConfirmation(5L, "secret"));

		assertThat(post("/api/bookings", BOOKING)).hasStatus(HttpStatus.CREATED).bodyJson().isStrictlyEqualTo("""
				{"bookingId": 5, "cancellationCode": "secret"}""");
	}

	@Test
	void rejectsInvalidBookingAndNamesTheFields() {
		MvcTestResult result = post("/api/bookings", """
				{"customerName": " ", "customerEmail": "nope", "seatIds": []}""");

		assertProblem(result, HttpStatus.BAD_REQUEST);
		assertThat(result).bodyJson()
			.extractingPath("$.errors")
			.asMap()
			.containsOnlyKeys("eventId", "customerName", "customerEmail", "seatIds");
		verifyNoInteractions(service);
	}

	@Test
	void rejectsMalformedRequests() {
		assertProblem(post("/api/bookings", "{not json"), HttpStatus.BAD_REQUEST);
		assertProblem(post("/api/bookings/abc/cancel", CANCELLATION), HttpStatus.BAD_REQUEST);
		assertProblem(post("/api/bookings/5/cancel", "{}"), HttpStatus.BAD_REQUEST);
		verifyNoInteractions(service);
	}

	@Test
	void rejectsFractionalIds() {
		assertProblem(post("/api/bookings", booking("1.9", "Asha", "asha@example.com", "[10]")),
				HttpStatus.BAD_REQUEST);
		assertProblem(post("/api/bookings", booking("1", "Asha", "asha@example.com", "[10.9]")),
				HttpStatus.BAD_REQUEST);
		verifyNoInteractions(service);
	}

	@Test
	void limitsSeatsPerBooking() {
		assertThat(post("/api/bookings", bookingOfSeats(10))).hasStatus(HttpStatus.CREATED);
		assertInvalidField(post("/api/bookings", bookingOfSeats(11)), "seatIds");
	}

	@Test
	void limitsNameAndEmailLength() {
		// 254 characters, with each part of the address within its own limit.
		String longestEmail = "a".repeat(64) + "@" + "b".repeat(63) + "." + "b".repeat(63) + "." + "b".repeat(61);

		assertThat(post("/api/bookings", booking("1", "n".repeat(200), longestEmail, "[10]")))
			.hasStatus(HttpStatus.CREATED);
		assertInvalidField(post("/api/bookings", booking("1", "n".repeat(201), longestEmail, "[10]")), "customerName");
		assertInvalidField(post("/api/bookings", booking("1", "Asha", longestEmail + "b", "[10]")), "customerEmail");
	}

	@Test
	void namesTheSeatThatIsNull() {
		MvcTestResult result = post("/api/bookings", booking("1", "Asha", "asha@example.com", "[10, null]"));

		assertInvalidField(result, "seatIds[1]");
		verifyNoInteractions(service);
	}

	@Test
	void rejectsBlankCancellationCode() {
		assertInvalidField(post("/api/bookings/5/cancel", "{\"cancellationCode\": \" \"}"), "cancellationCode");
		verifyNoInteractions(service);
	}

	@Test
	void hidesTheCauseOfUnexpectedErrors() {
		given(service.book(any())).willThrow(new IllegalStateException("database internals"));

		MvcTestResult result = post("/api/bookings", BOOKING);

		assertProblem(result, HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(result).bodyText().doesNotContain("database internals");
	}

	@Test
	void rejectsUnsupportedRequests() {
		assertProblem(mvc.post().uri("/api/bookings").contentType(MediaType.TEXT_PLAIN).content("x").exchange(),
				HttpStatus.UNSUPPORTED_MEDIA_TYPE);
		assertProblem(mvc.get().uri("/api/bookings").exchange(), HttpStatus.METHOD_NOT_ALLOWED);
		assertProblem(post("/api/bookings", ""), HttpStatus.BAD_REQUEST);
		verifyNoInteractions(service);
	}

	@Test
	void reportsWhyBookingFailed() {
		given(service.book(any())).willThrow(new NotFoundException("Event 1 not found"))
			.willThrow(new SeatUnavailableException(null))
			.willThrow(new EventClosedException(1L))
			.willThrow(new BookingBusyException(null));

		MvcTestResult notFound = post("/api/bookings", BOOKING);
		assertProblem(notFound, HttpStatus.NOT_FOUND);
		assertThat(notFound).bodyJson().extractingPath("$.detail").isEqualTo("Event 1 not found");
		MvcTestResult taken = post("/api/bookings", BOOKING);
		assertProblem(taken, HttpStatus.CONFLICT);
		assertThat(taken).bodyJson()
			.extractingPath("$.detail")
			.isEqualTo("One or more of the selected seats are already booked");
		MvcTestResult closed = post("/api/bookings", BOOKING);
		assertProblem(closed, HttpStatus.CONFLICT);
		assertThat(closed).bodyJson().extractingPath("$.detail").isEqualTo("Event 1 has already started");
		MvcTestResult busy = post("/api/bookings", BOOKING);
		assertProblem(busy, HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(busy).hasHeader("Retry-After", "1");
	}

	@Test
	void showsBooking() {
		EventDetails event = new EventDetails(1L, "Concert", "Main Hall", LocalDateTime.of(2030, 1, 1, 19, 30));
		given(service.get(5L, "secret")).willReturn(new BookingDetails(5L, BookingStatus.CONFIRMED, event, "Asha",
				"asha@example.com", LocalDateTime.of(2029, 12, 1, 9, 0),
				List.of(new BookingDetails.BookedSeat(10L, "A", 1, new BigDecimal("75.50")))));

		MvcTestResult result = mvc.get().uri("/api/bookings/5").header("Cancellation-Code", "secret").exchange();

		assertThat(result).hasStatus(HttpStatus.OK).hasHeader("Cache-Control", "no-store");
		assertThat(result).bodyJson().isStrictlyEqualTo("""
				{"bookingId": 5, "status": "CONFIRMED",
				 "event": {"eventId": 1, "name": "Concert", "venue": "Main Hall", "startsAt": "2030-01-01T19:30:00"},
				 "customerName": "Asha", "customerEmail": "asha@example.com", "createdAt": "2029-12-01T09:00:00",
				 "seats": [{"seatId": 10, "rowLabel": "A", "seatNumber": 1, "pricePaid": 75.50}]}""");
	}

	@Test
	void doesNotShowBookingWithoutTheRightCode() {
		given(service.get(5L, "wrong")).willThrow(new NotFoundException("No such booking"));

		assertProblem(mvc.get().uri("/api/bookings/5").header("Cancellation-Code", "wrong").exchange(),
				HttpStatus.NOT_FOUND);
		assertProblem(mvc.get().uri("/api/bookings/5").exchange(), HttpStatus.BAD_REQUEST);
	}

	@Test
	void cancelsBooking() {
		assertThat(post("/api/bookings/5/cancel", CANCELLATION)).hasStatus(HttpStatus.NO_CONTENT);

		verify(service).cancel(5L, "secret");
	}

	@Test
	void reportsWhyCancellationFailed() {
		willThrow(new NotFoundException("No such booking")).willThrow(new EventClosedException(1L))
			.willThrow(new BookingBusyException(null))
			.given(service)
			.cancel(5L, "secret");

		assertProblem(post("/api/bookings/5/cancel", CANCELLATION), HttpStatus.NOT_FOUND);
		assertProblem(post("/api/bookings/5/cancel", CANCELLATION), HttpStatus.CONFLICT);
		assertProblem(post("/api/bookings/5/cancel", CANCELLATION), HttpStatus.SERVICE_UNAVAILABLE);
	}

	private MvcTestResult post(String uri, String json) {
		return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
	}

	private static String booking(String eventId, String name, String email, String seatIds) {
		return """
				{"eventId": %s, "customerName": "%s", "customerEmail": "%s", "seatIds": %s}"""
			.formatted(eventId, name, email, seatIds);
	}

	private static String bookingOfSeats(int count) {
		return booking("1", "Asha", "asha@example.com", Collections.nCopies(count, 10).toString());
	}

	private static void assertInvalidField(MvcTestResult result, String field) {
		assertProblem(result, HttpStatus.BAD_REQUEST);
		assertThat(result).bodyJson().extractingPath("$.errors").asMap().containsOnlyKeys(field);
	}

	private static void assertProblem(MvcTestResult result, HttpStatus status) {
		assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
	}

}
