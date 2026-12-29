# ADR 0004 MySQL 좌석 관리와 회차별 상태 조회

- 날짜 2026-12-29
- 상태 제안
- 관련 작업 [이슈 #5](https://github.com/seatget-team/seatget/issues/5), [ERD #7](https://github.com/seatget-team/seatget/pull/7), [회차 CRUD #8](https://github.com/seatget-team/seatget/pull/8), [API 명세 #9](https://github.com/seatget-team/seatget/pull/9)

## 맥락

[ADR 0001](0001-initial-stack.md)은 MySQL 8.4와 Flyway, Testcontainers를 선택했습니다. [ADR 0002](0002-showtime-crud-layers.md)의 메모리 회차는 UUID를 사용하고, ERD의 회차는 숫자 ID와 상영관 참조를 사용합니다. 회차 입력과 선점 이력 보호 정책은 아직 검토 중입니다.

## 검토한 대안

- 메모리 좌석 CRUD로 먼저 확인하면 상영관별 고유 제약과 실제 회차 참조를 검증하기 어렵습니다.
- 메모리 회차를 바로 MySQL로 교체하면 기존 실행 절차와 검토 중인 회차 입력 계약을 한 번에 바꾸게 됩니다.

## 결정과 근거

- `local-mysql` 프로필에서만 JDBC와 Flyway를 활성화합니다. 두 로컬 프로필이 함께 지정돼도 메모리 회차가 MySQL 조회용 ID를 발급하지 않도록 메모리 회차 경로를 끕니다.
- [ERD 테이블 정의](../erd.md#테이블-정의)에서 영화·극장·상영관·물리 좌석·회차·회차별 좌석 6개 테이블만 [V1](../../backend/src/main/resources/db/migration/V1__create_showtimes_and_seats.sql)에 반영합니다. 예시 데이터는 분리합니다.
- 동일 위치의 동시 등록은 상영관·행·번호 고유 제약으로 판정합니다. 수정·삭제는 같은 트랜잭션에서 물리 좌석을 `FOR UPDATE`로 잠근 뒤 회차 참조를 확인합니다. `AVAILABLE`이어도 참조가 있으면 거부합니다. 이 잠금은 물리 좌석 관리에 한정합니다. 선점 방식은 X1에서 비교합니다.
- 회차와 좌석을 한 쿼리로 읽고 `UTC_TIMESTAMP(3)`를 응답의 `asOf`와 만료 판정에 함께 씁니다. 만료된 `HELD`만 `AVAILABLE`로 표시합니다. 조회가 저장된 상태나 선점 이력을 바꾸지 않습니다.
- #7에서 상태를 확장할 수 있도록 정한 `VARCHAR`와 개별 외래 키를 유지합니다. 다른 상영관 좌석이 연결됐거나 상태가 정의되지 않았거나 `HELD`에 만료 시각이 없으면 해당 회차 조회는 `500 INCONSISTENT_SEAT_DATA`를 반환합니다. 불완전한 좌석 목록을 노출하지 않고 서버 로그에 문제의 `showtime_seat` 행 ID를 남깁니다. 배치가 없는 회차는 정상적으로 빈 목록을 반환합니다.

## 결과와 재검토 조건

[MySQL 통합 테스트](../../backend/README.md#좌석-api-검증)는 별도 Gradle 작업으로 실행합니다. 회차 생성 시에는 같은 상영관의 좌석만 연결해야 합니다. 두 외래 키는 각각의 존재만 확인하므로 [예시 SQL](../../backend/src/test/resources/seat-demo.sql)에서 상영관 ID로 조인합니다. 회차 CRUD를 연결할 때 이 조건과 선점 이력이 있는 회차의 수정·삭제 정책을 다시 검토합니다. 병합 전에 저장소의 ERD와 #9의 API 명세를 대조하고, 공유 DB에 적용한 마이그레이션은 후속 버전으로 변경합니다.
