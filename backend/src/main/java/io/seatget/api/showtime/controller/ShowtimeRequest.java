package io.seatget.api.showtime.controller;

import java.time.Instant;

import io.seatget.api.showtime.domain.Showtime;
import jakarta.validation.constraints.NotBlank;

record ShowtimeRequest(
		@NotBlank String movieId,
		@NotBlank String movieTitle,
		@NotBlank String theaterName,
		@NotBlank String auditoriumName,
		@NotBlank String startsAt) {

	Showtime.Details toDetails() {
		return new Showtime.Details(movieId, movieTitle, theaterName, auditoriumName, Instant.parse(startsAt));
	}
}
