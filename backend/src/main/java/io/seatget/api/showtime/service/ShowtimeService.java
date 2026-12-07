package io.seatget.api.showtime.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import io.seatget.api.showtime.domain.Showtime;
import io.seatget.api.showtime.repository.ShowtimeRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("local-showtime")
public class ShowtimeService {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	private final ShowtimeRepository repository;

	public ShowtimeService(ShowtimeRepository repository) {
		this.repository = repository;
	}

	public Showtime create(Showtime.Details details) {
		Showtime showtime = new Showtime(UUID.randomUUID().toString(), details);
		repository.insert(showtime);
		return showtime;
	}

	public List<Showtime> findAll(LocalDate date, String movieId) {
		Instant start = date.atStartOfDay(SEOUL).toInstant();
		Instant end = date.plusDays(1).atStartOfDay(SEOUL).toInstant();
		return repository.findStartingBetween(start, end, movieId);
	}

	public Showtime findById(String showtimeId) {
		return repository.findById(showtimeId).orElseThrow(ShowtimeNotFoundException::new);
	}

	public Showtime update(String showtimeId, Showtime.Details details) {
		Showtime updated = new Showtime(showtimeId, details);
		if (!repository.replace(updated)) {
			throw new ShowtimeNotFoundException();
		}
		return updated;
	}

	public void delete(String showtimeId) {
		if (!repository.deleteById(showtimeId)) {
			throw new ShowtimeNotFoundException();
		}
	}
}
