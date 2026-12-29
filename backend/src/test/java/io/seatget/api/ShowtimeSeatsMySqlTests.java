package io.seatget.api;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ShowtimeSeatsMySqlTests extends MySqlIntegrationTest {

	private static final String PATH = "/api/v1/showtimes/{id}/seats";

	@Autowired
	private ObjectMapper mapper;

	@BeforeEach
	void prepareShowtimes() {
		new ResourceDatabasePopulator(new ClassPathResource("seat-demo.sql")).execute(jdbc.getDataSource());
	}

	@Test
	void keepsTheSameSeatIndependentAcrossShowtimes() throws Exception {
		jdbc.update("UPDATE showtime_seat SET status = 'CONFIRMED' WHERE showtime_id = 101 AND seat_id = 11");

		assertThat(readSeats(101).get("seats").get(0).get("status").asString()).isEqualTo("CONFIRMED");
		assertThat(readSeats(102).get("seats").get(0).get("status").asString()).isEqualTo("AVAILABLE");
	}

	@Test
	void aNewPhysicalSeatDoesNotChangeExistingShowtimes() throws Exception {
		jdbc.update("INSERT INTO seat (auditorium_id, row_label, seat_number) VALUES (2, 'B', 4)");
		assertThat(readSeats(101).get("seats").size()).isEqualTo(3);
		assertThat(readSeats(102).get("seats").size()).isEqualTo(3);
	}

	@Test
	void projectsExpiredHoldsAtDatabaseTimeWithoutChangingTheSeat() throws Exception {
		String setHold = """
				UPDATE showtime_seat SET status = ?, current_hold_id = ?,
				    hold_expires_at = UTC_TIMESTAMP(3) + INTERVAL ? MINUTE
				WHERE showtime_id = 101 AND seat_id = ?
				""";
		jdbc.update(setHold, "HELD", 501, -1, 11);
		jdbc.update(setHold, "HELD", 502, 1, 12);
		jdbc.update(setHold, "PAYMENT_PENDING", 503, -1, 13);

		long before = databaseMillis();
		JsonNode result = readSeats(101);
		assertThat(Instant.parse(result.get("asOf").asString()).toEpochMilli()).isBetween(before, databaseMillis());
		JsonNode seats = result.get("seats");
		assertThat(seats.size()).isEqualTo(3);
		assertThat(seats.get(0)).isEqualTo(mapper.readTree("""
				{"seatId":"11","row":"A","number":11,"status":"AVAILABLE"}
				"""));
		assertThat(seats.get(1).get("status").asString()).isEqualTo("HELD");
		assertThat(seats.get(2).get("status").asString()).isEqualTo("PAYMENT_PENDING");
		assertThat(jdbc.queryForObject("SELECT status FROM showtime_seat WHERE current_hold_id = 501", String.class))
				.isEqualTo("HELD");
	}

	@Test
	void distinguishesAnEmptyShowtimeFromMissingAndInvalidIds() throws Exception {
		jdbc.update("DELETE FROM showtime_seat WHERE showtime_id = 101");
		assertThat(readSeats(101).get("seats").isEmpty()).isTrue();
		mvc.perform(get(PATH, 999))
				.andExpect(status().isNotFound())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("SHOWTIME_NOT_FOUND"));
		for (String id : new String[]{"0", "invalid", "0x65", "0101"}) {
			mvc.perform(get(PATH, id))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		}
	}

	@Test
	void doesNotReturnAPartialListForSeatsFromAnotherAuditorium() throws Exception {
		jdbc.update("INSERT INTO auditorium (id, theater_id, name) VALUES (3, 1, 'Hall 2')");
		jdbc.update("INSERT INTO seat (id, auditorium_id, row_label, seat_number) VALUES (14, 3, 'A', 1)");
		jdbc.update("INSERT INTO showtime_seat (showtime_id, seat_id) VALUES (101, 14)");

		expectInconsistentSeatData();
		assertThat(readSeats(102).get("seats").size()).isEqualTo(3);
	}

	@Test
	void rejectsUnknownStatusesAndHoldsWithoutExpiry() throws Exception {
		for (String status : new String[]{"held", "HELD"}) {
			jdbc.update("UPDATE showtime_seat SET status = ? WHERE showtime_id = 101 AND seat_id = 11", status);
			expectInconsistentSeatData();
		}
	}

	private void expectInconsistentSeatData() throws Exception {
		mvc.perform(get(PATH, 101))
				.andExpect(status().isInternalServerError())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("INCONSISTENT_SEAT_DATA"))
				.andExpect(jsonPath("$.seats").doesNotExist());
	}

	@Test
	void enforcesMySqlConstraintsAfterMigratingAnEmptyDatabase() {
		assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO showtime (movie_id, auditorium_id, starts_at, price)
				VALUES (7, 2, '2030-06-10 01:00:00', 13000)
				""")).isInstanceOf(DuplicateKeyException.class);
		String assign = "INSERT INTO showtime_seat (showtime_id, seat_id) VALUES (?, ?)";
		assertThatThrownBy(() -> jdbc.update(assign, 101, 11)).isInstanceOf(DuplicateKeyException.class);
		assertThatThrownBy(() -> jdbc.update(assign, 101, 999)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("DELETE FROM showtime WHERE id = 101"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	private long databaseMillis() {
		return jdbc.queryForObject("SELECT UNIX_TIMESTAMP(NOW(3)) * 1000", Long.class);
	}

	private JsonNode readSeats(long showtimeId) throws Exception {
		var response = mvc.perform(get(PATH, showtimeId))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.showtimeId").value(Long.toString(showtimeId)))
				.andExpect(jsonPath("$.seats").isArray())
				.andReturn().getResponse();
		return mapper.readTree(response.getContentAsByteArray());
	}
}
