package io.seatget.api.showtime.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.seatget.api.showtime.domain.Showtime;

public interface ShowtimeRepository {

	void insert(Showtime showtime);

	List<Showtime> findStartingBetween(Instant fromInclusive, Instant toExclusive, String movieId);

	Optional<Showtime> findById(String showtimeId);

	boolean replace(Showtime showtime);

	boolean deleteById(String showtimeId);
}
