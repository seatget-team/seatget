package io.seatget.api.seat;

import java.sql.Statement;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
@Profile("local-mysql")
class SeatRepository {

	private static final RowMapper<Seat> SEAT = (rs, index) -> new Seat(
			rs.getLong("id"), rs.getLong("auditorium_id"), rs.getString("row_label"), rs.getInt("seat_number"));

	private final JdbcTemplate jdbc;

	SeatRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	boolean auditoriumExists(long auditoriumId) {
		return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM auditorium WHERE id = ?)", Boolean.class, auditoriumId);
	}

	List<Seat> findAll(long auditoriumId) {
		return jdbc.query("""
				SELECT id, auditorium_id, row_label, seat_number FROM seat
				WHERE auditorium_id = ? ORDER BY row_label, seat_number
				""", SEAT, auditoriumId);
	}

	Optional<Seat> find(long auditoriumId, long seatId) {
		return jdbc.query("""
				SELECT id, auditorium_id, row_label, seat_number FROM seat
				WHERE auditorium_id = ? AND id = ?
				""", SEAT, auditoriumId, seatId).stream().findFirst();
	}

	Optional<Seat> insert(long auditoriumId, String row, int number) {
		GeneratedKeyHolder keys = new GeneratedKeyHolder();
		int inserted = jdbc.update(connection -> {
			var statement = connection.prepareStatement("""
					INSERT INTO seat (auditorium_id, row_label, seat_number)
					SELECT id, ?, ? FROM auditorium WHERE id = ?
					""", Statement.RETURN_GENERATED_KEYS);
			statement.setString(1, row);
			statement.setInt(2, number);
			statement.setLong(3, auditoriumId);
			return statement;
		}, keys);
		if (inserted == 0) {
			return Optional.empty();
		}
		return Optional.of(new Seat(keys.getKey().longValue(), auditoriumId, row, number));
	}

	boolean lockSeat(long auditoriumId, long seatId) {
		return !jdbc.queryForList("SELECT id FROM seat WHERE auditorium_id = ? AND id = ? FOR UPDATE",
				Long.class, auditoriumId, seatId).isEmpty();
	}

	boolean isInUse(long seatId) {
		return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM showtime_seat WHERE seat_id = ?)",
				Boolean.class, seatId);
	}

	void update(Seat seat) {
		jdbc.update("UPDATE seat SET row_label = ?, seat_number = ? WHERE auditorium_id = ? AND id = ?",
				seat.row(), seat.number(), seat.auditoriumId(), seat.id());
	}

	void delete(long auditoriumId, long seatId) {
		jdbc.update("DELETE FROM seat WHERE auditorium_id = ? AND id = ?", auditoriumId, seatId);
	}
}
