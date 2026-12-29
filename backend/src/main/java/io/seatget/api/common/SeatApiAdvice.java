package io.seatget.api.common;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(basePackages = {"io.seatget.api.seat", "io.seatget.api.showtimeseat"})
@Profile("local-mysql")
class SeatApiAdvice {

	private static final Logger log = LoggerFactory.getLogger(SeatApiAdvice.class);

	@ModelAttribute
	void disableCaching(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
	}

	@ExceptionHandler({
			MethodArgumentNotValidException.class,
			MethodArgumentTypeMismatchException.class,
			HandlerMethodValidationException.class,
			HttpMessageNotReadableException.class
	})
	ProblemDetail invalidRequest() {
		return ApiProblem.INVALID_REQUEST.body();
	}

	@ExceptionHandler(ErrorResponseException.class)
	ProblemDetail problem(ErrorResponseException exception) {
		return exception.getBody();
	}

	@ExceptionHandler(DataRetrievalFailureException.class)
	ProblemDetail inconsistentSeatData(DataRetrievalFailureException exception) {
		log.error("Failed to read seat data", exception);
		return ApiProblem.INCONSISTENT_SEAT_DATA.body();
	}
}
