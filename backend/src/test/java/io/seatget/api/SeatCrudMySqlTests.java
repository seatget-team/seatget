package io.seatget.api;

import java.net.URI;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.RequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SeatCrudMySqlTests extends MySqlIntegrationTest {

	private static final String SEATS = "/api/v1/auditoriums/2/seats";
	private static final String OTHER_SEATS = "/api/v1/auditoriums/3/seats";
	private static final String A11 = "{\"row\":\"A\",\"number\":11}";
	private static final String B12 = "{\"row\":\"B\",\"number\":12}";

	@BeforeEach
	void prepareAuditoriums() {
		jdbc.update("INSERT INTO theater (id, name) VALUES (1, 'Demo Theater')");
		jdbc.update("INSERT INTO auditorium (id, theater_id, name) VALUES (2, 1, 'Hall 1'), (3, 1, 'Hall 2')");
	}

	@Test
	void createsListsUpdatesAndDeletesTheSameSeat() throws Exception {
		String location = create(SEATS, "{\"row\":\"  A  \",\"number\":11}");
		String seatId = location.substring(SEATS.length() + 1);

		mvc.perform(get(SEATS))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].seatId").value(seatId))
				.andExpect(jsonPath("$.items[0].auditoriumId").value("2"))
				.andExpect(jsonPath("$.items[0].row").value("A"))
				.andExpect(jsonPath("$.items[0].number").value(11));
		mvc.perform(put(location).contentType(MediaType.APPLICATION_JSON).content(B12))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.seatId").value(seatId))
				.andExpect(jsonPath("$.row").value("B"))
				.andExpect(jsonPath("$.number").value(12));
		mvc.perform(get(location))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.row").value("B"))
				.andExpect(jsonPath("$.number").value(12));
		mvc.perform(delete(location))
				.andExpect(status().isNoContent())
				.andExpect(content().string(""));
		expectProblem(get(location), 404, "SEAT_NOT_FOUND");
		mvc.perform(get(SEATS)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
	}

	@Test
	void scopesPositionsAndSeatIdsToTheSelectedAuditorium() throws Exception {
		String location = create(SEATS, A11);
		String wrongLocation = OTHER_SEATS + location.substring(SEATS.length());
		create(OTHER_SEATS, A11);

		mvc.perform(get(OTHER_SEATS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].auditoriumId").value("3"));
		expectProblem(get(wrongLocation), 404, "SEAT_NOT_FOUND");
		expectProblem(put(wrongLocation).contentType(MediaType.APPLICATION_JSON).content(B12), 404, "SEAT_NOT_FOUND");
		expectProblem(delete(wrongLocation), 404, "SEAT_NOT_FOUND");
		mvc.perform(get(location)).andExpect(status().isOk()).andExpect(jsonPath("$.row").value("A"));

		String missing = "/api/v1/auditoriums/99/seats";
		expectProblem(get(missing), 404, "AUDITORIUM_NOT_FOUND");
		expectProblem(post(missing).contentType(MediaType.APPLICATION_JSON).content(A11), 404, "AUDITORIUM_NOT_FOUND");
	}

	@Test
	void malformedIdsCannotDeleteAnExistingSeat() throws Exception {
		jdbc.update("INSERT INTO seat (id, auditorium_id, row_label, seat_number) VALUES (11, 2, 'A', 11)");
		for (String id : List.of("1%201", "0xB", "+11", "011", "0", "-1", "9223372036854775808")) {
			expectProblem(delete(URI.create(SEATS + "/" + id)), 400, "INVALID_REQUEST");
		}
		expectProblem(delete("/api/v1/auditoriums/0x2/seats/11"), 400, "INVALID_REQUEST");
		expectProblem(delete("/api/v1/auditoriums/02/seats/11"), 400, "INVALID_REQUEST");
		mvc.perform(get(SEATS + "/11")).andExpect(status().isOk()).andExpect(jsonPath("$.row").value("A"));
	}

	@Test
	void rowLimitCountsUnicodeCodePointsAfterTrimming() throws Exception {
		String row = "𠀀".repeat(10);
		String body = "{\"row\":\"  %s  \",\"number\":11}";
		String location = create(SEATS, body.formatted(row));
		mvc.perform(get(location)).andExpect(status().isOk()).andExpect(jsonPath("$.row").value(row));
		expectProblem(put(location).contentType(MediaType.APPLICATION_JSON).content(body.formatted(row + "A")),
				400, "INVALID_REQUEST");
	}

	@Test
	void rejectsInvalidPositionsWithoutInsertingRows() throws Exception {
		for (String invalid : List.of("{}", "{\"row\":\"   \",\"number\":1}", "{\"row\":\"ABCDEFGHIJK\",\"number\":1}",
				"{\"row\":\"A\",\"number\":0}", "{\"row\":\"A\",\"number\":1.5}",
				"{\"row\":\"A\",\"number\":\"1\"}", "{\"row\":1,\"number\":1}",
				"{\"row\":\"A\",\"number\":2147483648}")) {
			expectProblem(post(SEATS).contentType(MediaType.APPLICATION_JSON).content(invalid), 400, "INVALID_REQUEST");
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat", Integer.class)).isZero();
	}

	@Test
	void rejectsDuplicatePositionsOnCreateAndUpdate() throws Exception {
		create(SEATS, A11);
		String other = create(SEATS, B12);
		expectProblem(post(SEATS).contentType(MediaType.APPLICATION_JSON).content(A11), 409, "SEAT_POSITION_CONFLICT");
		expectProblem(put(other).contentType(MediaType.APPLICATION_JSON).content(A11), 409, "SEAT_POSITION_CONFLICT");
		mvc.perform(get(other))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.row").value("B"))
				.andExpect(jsonPath("$.number").value(12));
	}

	@Test
	void protectsSeatsReferencedByAShowtimeEvenWhenAvailable() throws Exception {
		jdbc.update("INSERT INTO seat (id, auditorium_id, row_label, seat_number) VALUES (11, 2, 'A', 11)");
		jdbc.update("INSERT INTO movie (id, title, running_minutes) VALUES (7, 'Demo Movie', 100)");
		jdbc.update("""
				INSERT INTO showtime (id, movie_id, auditorium_id, starts_at, price)
				VALUES (101, 7, 2, '2030-06-10 01:00:00', 12000)
				""");
		jdbc.update("INSERT INTO showtime_seat (showtime_id, seat_id) VALUES (101, 11)");

		String location = SEATS + "/11";
		expectProblem(put(location).contentType(MediaType.APPLICATION_JSON).content(B12), 409, "SEAT_IN_USE");
		expectProblem(delete(location), 409, "SEAT_IN_USE");
		mvc.perform(get(location))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.row").value("A"))
				.andExpect(jsonPath("$.number").value(11));
	}

	@Test
	void onlyOneConcurrentRequestCanCreateTheSamePosition() throws Exception {
		CyclicBarrier start = new CyclicBarrier(2);
		Callable<Integer> createSeat = () -> {
			start.await(5, TimeUnit.SECONDS);
			var result = mvc.perform(post(SEATS).contentType(MediaType.APPLICATION_JSON).content(A11));
			int responseStatus = result.andReturn().getResponse().getStatus();
			if (responseStatus == 409) {
				result.andExpect(jsonPath("$.code").value("SEAT_POSITION_CONFLICT"));
			}
			return responseStatus;
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var results = pool.invokeAll(List.of(createSeat, createSeat), 15, TimeUnit.SECONDS);
			assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(201, 409);
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat", Integer.class)).isEqualTo(1);
	}

	private String create(String path, String body) throws Exception {
		var result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.seatId").isString())
				.andExpect(jsonPath("$.auditoriumId").isString());
		String location = result.andReturn().getResponse().getHeader("Location");
		assertThat(location).startsWith(path + "/");
		result.andExpect(jsonPath("$.seatId").value(location.substring(path.length() + 1)));
		return location;
	}

	private void expectProblem(RequestBuilder request, int expectedStatus, String code) throws Exception {
		mvc.perform(request)
				.andExpect(status().is(expectedStatus))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.status").value(expectedStatus))
				.andExpect(jsonPath("$.code").value(code));
	}
}
