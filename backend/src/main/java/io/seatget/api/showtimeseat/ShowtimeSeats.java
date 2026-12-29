package io.seatget.api.showtimeseat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

record ShowtimeSeats(String showtimeId, Instant asOf, List<Seat> seats) {

	record Seat(String seatId, String row, int number, Status status) {
	}

	enum Status {
		AVAILABLE, HELD, PAYMENT_PENDING, CONFIRMED;

		Status at(LocalDateTime asOf, LocalDateTime expiresAt) {
			if (this == HELD && expiresAt != null && !asOf.isBefore(expiresAt)) {
				return AVAILABLE;
			}
			return this;
		}
	}
}
