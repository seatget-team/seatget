package io.seatget.api.showtimeseat;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("local-mysql")
class ShowtimeSeatRepository {

	private static final String FIND_SEATS = """
			SELECT st.id AS showtime_id, UTC_TIMESTAMP(3) AS as_of,
			       ss.id AS assignment_id, s.id AS seat_id, s.row_label, s.seat_number, ss.status, ss.hold_expires_at
			FROM showtime st
			LEFT JOIN showtime_seat ss ON ss.showtime_id = st.id
			LEFT JOIN seat s ON s.id = ss.seat_id AND s.auditorium_id = st.auditorium_id
			WHERE st.id = ?
			ORDER BY s.row_label, s.seat_number, s.id
			""";

	private final JdbcTemplate jdbc;

	ShowtimeSeatRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	Optional<ShowtimeSeats> findByShowtimeId(long showtimeId) {
		return jdbc.query(FIND_SEATS, ShowtimeSeatRepository::read, showtimeId);
	}

	private static Optional<ShowtimeSeats> read(ResultSet rs) throws SQLException {
		// LEFT JOIN은 좌석이 없는 회차도 한 행을 반환한다.
		if (!rs.next()) {
			return Optional.empty();
		}
		String showtimeId = rs.getString("showtime_id");
		LocalDateTime asOf = rs.getObject("as_of", LocalDateTime.class);
		List<ShowtimeSeats.Seat> seats = new ArrayList<>();
		do {
			Long assignmentId = rs.getObject("assignment_id", Long.class);
			if (assignmentId != null) {
				seats.add(readSeat(rs, assignmentId, asOf));
			}
		} while (rs.next());
		return Optional.of(new ShowtimeSeats(showtimeId, asOf.toInstant(ZoneOffset.UTC), seats));
	}

	private static ShowtimeSeats.Seat readSeat(ResultSet rs, long assignmentId, LocalDateTime asOf) throws SQLException {
		String seatId = rs.getString("seat_id");
		if (seatId == null) {
			throw new DataRetrievalFailureException("Auditorium mismatch for showtime_seat " + assignmentId);
		}
		ShowtimeSeats.Status status;
		try {
			status = ShowtimeSeats.Status.valueOf(rs.getString("status"));
		} catch (IllegalArgumentException invalidStatus) {
			throw new DataRetrievalFailureException("Unknown status for showtime_seat " + assignmentId);
		}
		LocalDateTime expiresAt = rs.getObject("hold_expires_at", LocalDateTime.class);
		if (status == ShowtimeSeats.Status.HELD && expiresAt == null) {
			throw new DataRetrievalFailureException("Missing hold expiry for showtime_seat " + assignmentId);
		}
		return new ShowtimeSeats.Seat(seatId, rs.getString("row_label"), rs.getInt("seat_number"),
				status.at(asOf, expiresAt));
	}
}
