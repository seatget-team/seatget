package io.seatget.api.showtime.controller;

import java.net.URI;
import java.time.format.DateTimeParseException;

import io.seatget.api.showtime.service.ShowtimeNotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = ShowtimeController.class)
@Profile("local-showtime")
class ShowtimeProblemHandler {

	@ExceptionHandler({
			MissingServletRequestParameterException.class,
			HttpMessageNotReadableException.class,
			MethodArgumentNotValidException.class,
			DateTimeParseException.class
	})
	ProblemDetail invalidRequest() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(
				HttpStatus.BAD_REQUEST, "필수 필드와 날짜·시간 형식을 확인해 주세요.");
		problem.setType(URI.create("urn:seatget:problem:invalid-request"));
		problem.setTitle("요청 형식이 올바르지 않습니다");
		problem.setProperty("code", "INVALID_REQUEST");
		return problem;
	}

	@ExceptionHandler(ShowtimeNotFoundException.class)
	ProblemDetail showtimeNotFound() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(
				HttpStatus.NOT_FOUND, "요청한 상영 회차가 존재하지 않습니다.");
		problem.setType(URI.create("urn:seatget:problem:showtime-not-found"));
		problem.setTitle("상영 회차를 찾을 수 없습니다");
		problem.setProperty("code", "SHOWTIME_NOT_FOUND");
		return problem;
	}
}
