package com.example.booking.service;

import java.util.List;

/** Some of the events, and whether another page follows. */
public record EventPage(List<EventDetails> events, boolean hasMore) {
}
