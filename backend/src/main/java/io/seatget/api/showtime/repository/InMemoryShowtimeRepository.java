package io.seatget.api.showtime.repository;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import io.seatget.api.showtime.domain.Showtime;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("local-showtime")
class InMemoryShowtimeRepository implements ShowtimeRepository {

	private final ConcurrentMap<String, Showtime> showtimes = new ConcurrentHashMap<>();

	@Override
	public void insert(Showtime showtime) {
		if (showtimes.putIfAbsent(showtime.showtimeId(), showtime) != null) {
			throw new IllegalStateException("Duplicate showtime ID");
		}
	}

	@Override
	public List<Showtime> findStartingBetween(Instant fromInclusive, Instant toExclusive, String movieId) {
		return showtimes.values().stream()
				.filter(showtime -> !showtime.details().startsAt().isBefore(fromInclusive))
				.filter(showtime -> showtime.details().startsAt().isBefore(toExclusive))
				.filter(showtime -> movieId == null || movieId.equals(showtime.details().movieId()))
				.sorted(Comparator.comparing((Showtime showtime) -> showtime.details().startsAt())
						.thenComparing(Showtime::showtimeId))
				.toList();
	}

	@Override
	public Optional<Showtime> findById(String showtimeId) {
		return Optional.ofNullable(showtimes.get(showtimeId));
	}

	@Override
	public boolean replace(Showtime showtime) {
		return showtimes.replace(showtime.showtimeId(), showtime) != null;
	}

	@Override
	public boolean deleteById(String showtimeId) {
		return showtimes.remove(showtimeId) != null;
	}
}
