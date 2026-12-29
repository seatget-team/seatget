package io.seatget.api.seat;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.seatget.api.common.PathId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.hibernate.validator.constraints.CodePointLength;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

@RestController
@Profile("local-mysql")
@RequestMapping(SeatController.PATH)
class SeatController {

	static final String PATH = "/api/v1/auditoriums/{auditoriumId}/seats";

	private final SeatService service;

	SeatController(SeatService service) {
		this.service = service;
	}

	@PostMapping
	ResponseEntity<SeatResponse> create(@PathVariable PathId auditoriumId,
			@Valid @RequestBody SeatRequest request) {
		Seat seat = service.create(auditoriumId.value(), request.row(), request.number());
		var location = UriComponentsBuilder.fromPath(PATH + "/{seatId}").build(seat.auditoriumId(), seat.id());
		return ResponseEntity.created(location).body(SeatResponse.from(seat));
	}

	@GetMapping
	SeatList list(@PathVariable PathId auditoriumId) {
		return new SeatList(service.list(auditoriumId.value()).stream().map(SeatResponse::from).toList());
	}

	@GetMapping("/{seatId}")
	SeatResponse find(@PathVariable PathId auditoriumId, @PathVariable PathId seatId) {
		return SeatResponse.from(service.find(auditoriumId.value(), seatId.value()));
	}

	@PutMapping("/{seatId}")
	SeatResponse update(@PathVariable PathId auditoriumId, @PathVariable PathId seatId,
			@Valid @RequestBody SeatRequest request) {
		Seat seat = new Seat(seatId.value(), auditoriumId.value(), request.row(), request.number());
		return SeatResponse.from(service.update(seat));
	}

	@DeleteMapping("/{seatId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable PathId auditoriumId, @PathVariable PathId seatId) {
		service.delete(auditoriumId.value(), seatId.value());
	}

	record SeatRequest(@NotBlank @CodePointLength(max = 10) String row, @Positive int number) {
		@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
		static SeatRequest from(JsonNode body) {
			JsonNode row = body.path("row");
			JsonNode number = body.path("number");
			if (!row.isString() || !number.isIntegralNumber() || !number.canConvertToInt()) {
				throw new IllegalArgumentException("Expected a string row and an integer seat number");
			}
			return new SeatRequest(row.stringValue().strip(), number.intValue());
		}
	}

	record SeatResponse(String seatId, String auditoriumId, String row, int number) {
		static SeatResponse from(Seat seat) {
			return new SeatResponse(Long.toString(seat.id()), Long.toString(seat.auditoriumId()), seat.row(), seat.number());
		}
	}

	record SeatList(List<SeatResponse> items) {
	}
}
