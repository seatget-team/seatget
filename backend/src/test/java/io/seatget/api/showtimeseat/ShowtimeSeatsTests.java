package io.seatget.api.showtimeseat;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;

import static io.seatget.api.showtimeseat.ShowtimeSeats.Status.AVAILABLE;
import static io.seatget.api.showtimeseat.ShowtimeSeats.Status.CONFIRMED;
import static io.seatget.api.showtimeseat.ShowtimeSeats.Status.HELD;
import static io.seatget.api.showtimeseat.ShowtimeSeats.Status.PAYMENT_PENDING;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ShowtimeSeatsTests {

	private static final LocalDateTime EXPIRES_AT = LocalDateTime.parse("2030-06-10T00:05:10");

	@Test
	void heldSeatBecomesAvailableAtTheExactExpiryTime() {
		assertEquals(HELD, HELD.at(EXPIRES_AT.minus(1, ChronoUnit.MILLIS), EXPIRES_AT));
		assertEquals(AVAILABLE, HELD.at(EXPIRES_AT, EXPIRES_AT));
		assertEquals(AVAILABLE, HELD.at(EXPIRES_AT.plus(1, ChronoUnit.MILLIS), EXPIRES_AT));
	}

	@Test
	void expiryDoesNotReleasePendingPaymentsOrConfirmedSeats() {
		LocalDateTime asOf = EXPIRES_AT.plusMinutes(1);
		assertEquals(PAYMENT_PENDING, PAYMENT_PENDING.at(asOf, EXPIRES_AT));
		assertEquals(CONFIRMED, CONFIRMED.at(asOf, EXPIRES_AT));
		assertEquals(AVAILABLE, AVAILABLE.at(asOf, null));
	}
}
