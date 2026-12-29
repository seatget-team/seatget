package io.seatget.api.common;

import java.net.URI;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

public enum ApiProblem {

	INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다", "요청 경로와 필수 필드의 형식 및 범위를 확인해 주세요."),
	AUDITORIUM_NOT_FOUND(HttpStatus.NOT_FOUND, "상영관을 찾을 수 없습니다", "요청한 상영관이 존재하지 않습니다."),
	SEAT_NOT_FOUND(HttpStatus.NOT_FOUND, "좌석을 찾을 수 없습니다", "해당 상영관에 요청한 좌석이 없습니다."),
	SHOWTIME_NOT_FOUND(HttpStatus.NOT_FOUND, "상영 회차를 찾을 수 없습니다", "요청한 상영 회차가 존재하지 않습니다."),
	SEAT_POSITION_CONFLICT(HttpStatus.CONFLICT, "좌석 위치가 중복됩니다", "같은 상영관에 동일한 행과 번호의 좌석이 있습니다."),
	SEAT_IN_USE(HttpStatus.CONFLICT, "사용 중인 좌석입니다", "회차에 배치된 좌석은 수정하거나 삭제할 수 없습니다."),
	INCONSISTENT_SEAT_DATA(HttpStatus.INTERNAL_SERVER_ERROR, "좌석 정보를 확인할 수 없습니다",
			"회차의 좌석 배치 또는 상태 정보가 올바르지 않습니다.");

	private final HttpStatus status;
	private final String title;
	private final String detail;

	ApiProblem(HttpStatus status, String title, String detail) {
		this.status = status;
		this.title = title;
		this.detail = detail;
	}

	ProblemDetail body() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setType(URI.create("urn:seatget:problem:" + name().toLowerCase(Locale.ROOT).replace('_', '-')));
		problem.setTitle(title);
		problem.setProperty("code", name());
		return problem;
	}

	public ErrorResponseException exception() {
		return new ErrorResponseException(status, body(), null);
	}
}
