package io.seatget.api.showtime.domain;

import java.time.Instant;

public record Showtime(String showtimeId, Details details) {

	public record Details(
			String movieId,
			String movieTitle,
			String theaterName,
			String auditoriumName,
			Instant startsAt) {
	}
}
