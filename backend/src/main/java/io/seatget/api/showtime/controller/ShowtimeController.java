package io.seatget.api.showtime.controller;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

import io.seatget.api.showtime.service.ShowtimeService;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ShowtimeController.PATH)
@Profile("local-showtime & !local-mysql")
class ShowtimeController {

	static final String PATH = "/api/v1/showtimes";
	private static final Pattern DATE_FORMAT = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

	private final ShowtimeService service;

	ShowtimeController(ShowtimeService service) {
		this.service = service;
	}

	@PostMapping
	ResponseEntity<ShowtimeResponse> create(@Valid @RequestBody ShowtimeRequest request) {
		ShowtimeResponse response = ShowtimeResponse.from(service.create(request.toDetails()));
		return ResponseEntity.created(URI.create(PATH + "/" + response.showtimeId())).body(response);
	}

	@GetMapping
	ShowtimeResponse.ListResponse findAll(
			@RequestParam String date,
			@RequestParam(required = false) String movieId) {
		if (!DATE_FORMAT.matcher(date).matches()) {
			throw new DateTimeParseException("Expected YYYY-MM-DD", date, 0);
		}
		return new ShowtimeResponse.ListResponse(service.findAll(LocalDate.parse(date), movieId).stream()
				.map(ShowtimeResponse::from)
				.toList());
	}

	@GetMapping("/{showtimeId}")
	ShowtimeResponse findById(@PathVariable String showtimeId) {
		return ShowtimeResponse.from(service.findById(showtimeId));
	}

	@PutMapping("/{showtimeId}")
	ShowtimeResponse update(@PathVariable String showtimeId, @Valid @RequestBody ShowtimeRequest request) {
		return ShowtimeResponse.from(service.update(showtimeId, request.toDetails()));
	}

	@DeleteMapping("/{showtimeId}")
	ResponseEntity<Void> delete(@PathVariable String showtimeId) {
		service.delete(showtimeId);
		return ResponseEntity.noContent().build();
	}
}
