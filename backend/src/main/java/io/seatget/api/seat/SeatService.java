package io.seatget.api.seat;

import java.util.List;

import io.seatget.api.common.ApiProblem;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local-mysql")
class SeatService {

	private final SeatRepository seats;

	SeatService(SeatRepository seats) {
		this.seats = seats;
	}

	Seat create(long auditoriumId, String row, int number) {
		try {
			return seats.insert(auditoriumId, row, number)
					.orElseThrow(ApiProblem.AUDITORIUM_NOT_FOUND::exception);
		} catch (DuplicateKeyException conflict) {
			throw ApiProblem.SEAT_POSITION_CONFLICT.exception();
		}
	}

	List<Seat> list(long auditoriumId) {
		requireAuditorium(auditoriumId);
		return seats.findAll(auditoriumId);
	}

	Seat find(long auditoriumId, long seatId) {
		requireAuditorium(auditoriumId);
		return seats.find(auditoriumId, seatId).orElseThrow(ApiProblem.SEAT_NOT_FOUND::exception);
	}

	@Transactional
	Seat update(Seat seat) {
		lockUnusedSeat(seat.auditoriumId(), seat.id());
		try {
			seats.update(seat);
			return seat;
		} catch (DuplicateKeyException conflict) {
			throw ApiProblem.SEAT_POSITION_CONFLICT.exception();
		}
	}

	@Transactional
	void delete(long auditoriumId, long seatId) {
		lockUnusedSeat(auditoriumId, seatId);
		seats.delete(auditoriumId, seatId);
	}

	private void lockUnusedSeat(long auditoriumId, long seatId) {
		// 좌석 행을 먼저 잠가 사용 여부 확인 중 회차별 좌석의 FK 참조가 추가되지 않게 한다.
		if (!seats.lockSeat(auditoriumId, seatId)) {
			requireAuditorium(auditoriumId);
			throw ApiProblem.SEAT_NOT_FOUND.exception();
		}
		if (seats.isInUse(seatId)) {
			throw ApiProblem.SEAT_IN_USE.exception();
		}
	}

	private void requireAuditorium(long auditoriumId) {
		if (!seats.auditoriumExists(auditoriumId)) {
			throw ApiProblem.AUDITORIUM_NOT_FOUND.exception();
		}
	}
}
