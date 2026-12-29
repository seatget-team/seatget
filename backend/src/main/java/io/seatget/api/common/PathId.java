package io.seatget.api.common;

/** 경로 ID는 선행 0이 없는 10진 양의 정수만 허용한다. */
public record PathId(long value) {

	public PathId {
		if (value <= 0) {
			throw new IllegalArgumentException("ID must be positive");
		}
	}

	public static PathId valueOf(String text) {
		if (!text.matches("[1-9][0-9]*")) {
			throw new IllegalArgumentException("Expected a positive decimal ID without leading zeros");
		}
		return new PathId(Long.parseLong(text));
	}
}
