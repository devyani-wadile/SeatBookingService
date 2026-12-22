package com.example.booking.web;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.booking.service.BookingConfirmation;
import com.example.booking.service.BookingDetails;
import com.example.booking.service.BookingRequest;
import com.example.booking.service.BookingService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

	private final BookingService service;

	public BookingController(BookingService service) {
		this.service = service;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public BookingConfirmation book(@Valid @RequestBody BookingRequest request) {
		return service.book(request);
	}

	/** The code is in a header because URLs end up in logs and browser history. */
	@GetMapping("/{bookingId}")
	public ResponseEntity<BookingDetails> get(@PathVariable Long bookingId,
			@RequestHeader("Cancellation-Code") String cancellationCode) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(bookingId, cancellationCode));
	}

	/** The code is in the body because URLs end up in logs and browser history. */
	@PostMapping("/{bookingId}/cancel")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void cancel(@PathVariable Long bookingId, @Valid @RequestBody CancellationRequest request) {
		service.cancel(bookingId, request.cancellationCode());
	}

}
