package io.seatget.api.showtimeseat;

import io.seatget.api.common.ApiProblem;
import io.seatget.api.common.PathId;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local-mysql")
class ShowtimeSeatController {

	private final ShowtimeSeatRepository repository;

	ShowtimeSeatController(ShowtimeSeatRepository repository) {
		this.repository = repository;
	}

	@GetMapping("/api/v1/showtimes/{showtimeId}/seats")
	ShowtimeSeats findSeats(@PathVariable PathId showtimeId) {
		return repository.findByShowtimeId(showtimeId.value())
				.orElseThrow(ApiProblem.SHOWTIME_NOT_FOUND::exception);
	}
}
