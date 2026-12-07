package io.seatget.api.showtime.controller;

import java.time.Instant;
import java.util.List;

import io.seatget.api.showtime.domain.Showtime;

record ShowtimeResponse(
		String showtimeId,
		String movieId,
		String movieTitle,
		String theaterName,
		String auditoriumName,
		Instant startsAt) {

	static ShowtimeResponse from(Showtime showtime) {
		Showtime.Details details = showtime.details();
		return new ShowtimeResponse(showtime.showtimeId(), details.movieId(), details.movieTitle(),
				details.theaterName(), details.auditoriumName(), details.startsAt());
	}

	record ListResponse(List<ShowtimeResponse> items) {
	}
}
