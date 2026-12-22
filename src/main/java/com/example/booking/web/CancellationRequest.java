package com.example.booking.web;

import jakarta.validation.constraints.NotBlank;

public record CancellationRequest(@NotBlank String cancellationCode) {
}
