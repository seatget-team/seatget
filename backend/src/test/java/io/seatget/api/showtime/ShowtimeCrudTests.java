package io.seatget.api.showtime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-showtime")
class ShowtimeCrudTests {

	private static final String PATH = "/api/v1/showtimes";

	@Autowired
	private MockMvc mvc;

	@Test
	void createsReadsUpdatesAndDeletesTheSameShowtime() throws Exception {
		String location = create("movie_demo", "2030-02-01T10:00:00+09:00");
		String showtimeId = location.substring(PATH.length() + 1);

		mvc.perform(get(location))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.showtimeId").value(showtimeId))
				.andExpect(jsonPath("$.startsAt").value("2030-02-01T01:00:00Z"));

		mvc.perform(put(location).contentType(MediaType.APPLICATION_JSON)
						.content(payload("movie_demo", "2030-02-01T03:00:00Z")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.showtimeId").value(showtimeId))
				.andExpect(jsonPath("$.startsAt").value("2030-02-01T03:00:00Z"));
		mvc.perform(get(location))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.startsAt").value("2030-02-01T03:00:00Z"));

		mvc.perform(delete(location))
				.andExpect(status().isNoContent())
				.andExpect(content().string(""));
		mvc.perform(get(location))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("SHOWTIME_NOT_FOUND"));
	}

	@Test
	void filtersByTheSeoulDateAndOptionalMovieId() throws Exception {
		create("movie_a", "2030-06-09T14:59:59Z");
		create("movie_b", "2030-06-09T15:00:00Z");
		create("movie_a", "2030-06-10T14:59:59Z");
		create("movie_a", "2030-06-10T15:00:00Z");

		mvc.perform(get(PATH).param("date", "2030-06-10"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(2))
				.andExpect(jsonPath("$.items[0].startsAt").value("2030-06-09T15:00:00Z"))
				.andExpect(jsonPath("$.items[1].startsAt").value("2030-06-10T14:59:59Z"));
		mvc.perform(get(PATH).param("date", "2030-06-10").param("movieId", "movie_a"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].movieId").value("movie_a"));
		mvc.perform(get(PATH).param("date", "2030-06-10").param("movieId", "unknown"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items").isEmpty());
	}

	@Test
	void rejectsMissingOrMalformedInputWithProblemDetails() throws Exception {
		mvc.perform(get(PATH))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		mvc.perform(get(PATH).param("date", "2030-02-30"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		mvc.perform(get(PATH).param("date", "2030-02-28+09:00"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
						.content(payload(" ", "2030-02-01T03:00:00Z")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
						.content(payload("movie_demo", "2030-02-01T03:00:00")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private String create(String movieId, String startsAt) throws Exception {
		return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(payload(movieId, startsAt)))
				.andExpect(status().isCreated())
				.andExpect(header().exists("Location"))
				.andExpect(jsonPath("$.movieId").value(movieId))
				.andReturn().getResponse().getHeader("Location");
	}

	private String payload(String movieId, String startsAt) {
		return """
				{
				  "movieId": "%s",
				  "movieTitle": "Demo Movie",
				  "theaterName": "Demo Theater",
				  "auditoriumName": "Hall 1",
				  "startsAt": "%s"
				}
				""".formatted(movieId, startsAt);
	}
}
