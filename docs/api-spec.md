# SeatGet API 명세 초안

[이슈 #3](https://github.com/seatget-team/seatget/issues/3)의 검토용 명세입니다. [첫 시연](mvp.md)에서는 회차와 좌석을 조회하고 한 좌석을 선점한 뒤 직접 확정합니다. 결제는 후속 Mock PG 단계에서 다룹니다.

| 구분 | 범위와 근거 |
| --- | --- |
| 메모리 회차 | [PR #8](https://github.com/seatget-team/seatget/pull/8)의 `local-showtime` 프로필에서 [회차 CRUD](#회차-crud)를 제공합니다. 메모리 데이터는 재시작하면 사라집니다. |
| MySQL 좌석 | [PR #10](https://github.com/seatget-team/seatget/pull/10)의 `local-mysql` 프로필에서 [물리 좌석 CRUD](#물리-좌석-crud)와 회차별 좌석 조회를 제공합니다. MySQL 회차 CRUD는 후속 구현입니다. |
| 첫 시연 | [ERD](erd.md)와 [좌석 상태 모델](state-model.md)을 기준으로 [데이터 준비](#시연-데이터-준비)와 [예매 흐름](#첫-시연-api)을 정의합니다. [요청자 식별](#예매-요청자-식별)에는 실험용 `X-Holder-Id` 헤더를 사용합니다. |

## 설계 원칙

1. **조회는 현재 상태를 보여 주고, 쓰기 요청은 변경 시점에 가용성을 판단합니다.** 좌석은 `showtimeId`와 `seatId`로 식별합니다. 기본 조회는 MySQL을 기준으로 하고, 좌석 응답에는 `Cache-Control: no-store`를 적용합니다. 빈 좌석으로 조회되었더라도 다른 요청이 먼저 선점했다면 `409 SEAT_UNAVAILABLE`을 반환합니다.
2. **만료 기준은 좌석 잠금을 얻은 뒤 확인한 DB 시각입니다.** 선점 기본 유효 시간은 5분입니다. 첫 확정 또는 결제 접수는 판정 시각이 `expiresAt`보다 앞서야 성공합니다. 만료 정리와 반환은 대상 선점 ID가 현재 선점과 일치할 때만 좌석에 반영합니다.
3. **응답이 유실되어도 같은 요청을 안전하게 재전송할 수 있어야 합니다.** 선점과 결제 생성에는 `Idempotency-Key`를 요구합니다. 요청자와 API 동작별로 키를 구분합니다. `(holder_id, operation, idempotency_key)` 조합이 같으면 경로와 본문을 비교해 일치할 때 최초 성공 또는 접수 응답을 재전송합니다. 경로나 본문이 다르면 `409 IDEMPOTENCY_KEY_REUSED`입니다. 키와 결과를 도메인 변경과 함께 DB에 저장해 동시 요청과 재시작 후 재전송에도 한 건만 반영합니다.
4. **결제 접수와 확정을 구분합니다.** 결제 단계에서 예약 확정의 근거는 Mock PG의 승인입니다. 타임아웃이나 응답 유실로 결과를 알 수 없다면 결제는 `PENDING`, 좌석은 `PAYMENT_PENDING`을 유지합니다. 동일 주문이 통지와 재조회 양쪽으로 들어와도 확정은 한 번만 반영합니다.
5. **공개 계약을 고정하고, 구현 방식은 실험으로 비교합니다.** 잠금이나 만료 처리 방식은 같은 API에서 같은 데이터와 부하로 비교합니다. 기획안의 문제 재현용 기준 구현은 실험 설정에서 실행합니다. 채택한 방식은 [ADR](adr/README.md)에 기록합니다.

### 공통 규약

- 사용자 API 경로는 `/api/v1`을 기준으로 합니다. JSON 필드명은 `camelCase`, ID는 문자열입니다. `date`는 한국 시간 기준 `YYYY-MM-DD`를 받고, `startsAt`, `expiresAt`, `asOf`는 UTC ISO 8601 형식으로 응답합니다.
- 본문이 있는 요청과 성공 응답은 `application/json`을 사용합니다. 선점과 결제 생성에는 `Idempotency-Key` 헤더가 필요합니다. 누락되거나 공백이면 `400 INVALID_REQUEST`입니다.
- `201`은 생성 성공, `202`는 비동기 접수, `204`는 응답 본문 없이 처리 완료, `409`는 현재 상태와의 충돌에 사용합니다. [HTTP 상태 코드](https://www.rfc-editor.org/rfc/rfc9110.html#section-15)
- 오류 응답은 `application/problem+json`을 사용합니다. 클라이언트는 고정된 `code`로 분기하고, `detail`을 화면에 사용할 수 있습니다. [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html#section-3)

```json
{
  "type": "urn:seatget:problem:seat-unavailable",
  "title": "좌석을 선점할 수 없습니다",
  "status": 409,
  "code": "SEAT_UNAVAILABLE",
  "detail": "좌석 상태를 새로 조회한 뒤 다른 좌석을 선택해 주세요."
}
```

### 예매 요청자 식별

[도메인 설계 #6](https://github.com/seatget-team/seatget/issues/6)의 [요청 주체 규칙 #12](https://github.com/seatget-team/seatget/pull/12)에 따라 첫 시연에서는 `X-Holder-Id`로 요청자를 구분합니다. 클라이언트가 직접 지정하는 실험용 값이므로 사용자의 신원을 인증하지 않습니다. 예시에서는 `A`와 `B`를 사용하고, 부하 테스트에서는 가상 사용자마다 다른 값을 보냅니다.

- **필수 요청** · 선점 생성·반환, 예약 확정, 결제 접수·조회에 필요합니다. 회차·좌석 조회에는 필요하지 않습니다.
- **형식** · 앞뒤 공백을 제거한 뒤 1~64자입니다. 헤더가 없거나 공백 제거 후 비어 있으면 `401 HOLDER_REQUIRED`를 반환합니다. 이 초안에서는 64자 초과 시 `400 INVALID_REQUEST`를 제안합니다.
- **소유자 확인** · 선점 생성 시 앞뒤 공백을 제거한 값을 `seat_hold.holder_id`에 저장하고, 확정 시 같은 값을 `reservation.holder_id`에 기록합니다. 선점 ID로 들어온 요청은 기존 예약이나 결제 결과를 조회하기 전에 헤더 값과 선점 소유자를 비교합니다. 타인의 선점과 없는 선점은 모두 `404 HOLD_NOT_FOUND`, 타인의 결제와 없는 결제는 모두 `404 PAYMENT_NOT_FOUND`입니다.

## 시연 데이터 준비

[이슈 #5](https://github.com/seatget-team/seatget/issues/5)의 데이터 준비용 API입니다. 아래 경로는 모두 `/api/v1` 아래에 있습니다. `PUT`은 전체 교체이며 등록과 같은 필드를 모두 받습니다. `POST`는 응답의 ID로 만든 상세 경로를 `Location`에 반환합니다. 삭제에 성공하면 본문 없이 `204`를 반환합니다.

### 회차 CRUD

| 메서드·경로 | 요청 | 성공 응답 | 오류 |
| --- | --- | --- | --- |
| `POST /showtimes` | 아래 회차 등록 본문 | `201` 회차 한 건 | `400 INVALID_REQUEST` |
| `GET /showtimes` | `date` 필수, `movieId` 선택 | `200` 목록. 시작 시각, 회차 ID 순 | `400 INVALID_REQUEST` |
| `GET /showtimes/{showtimeId}` | 회차 ID | `200` 회차 한 건 | `404 SHOWTIME_NOT_FOUND` |
| `PUT /showtimes/{showtimeId}` | 회차 ID와 등록 본문 | `200` 같은 ID의 수정된 회차 | `400 INVALID_REQUEST`, `404 SHOWTIME_NOT_FOUND` |
| `DELETE /showtimes/{showtimeId}` | 회차 ID | `204` | `404 SHOWTIME_NOT_FOUND` |

**메모리 회차 요청** · `local-showtime`의 `POST /api/v1/showtimes`와 `PUT /api/v1/showtimes/{showtimeId}`는 아래 다섯 문자열을 받습니다. 빈 값과 공백만 있는 값은 거절합니다. `startsAt`에는 `Z` 또는 UTC 오프셋이 필요합니다.

```json
{
  "movieId": "7",
  "movieTitle": "Demo Movie",
  "theaterName": "Demo Theater",
  "auditoriumName": "Hall 1",
  "startsAt": "2030-06-10T10:00:00+09:00"
}
```

**메모리 회차 등록 응답 예시** · `201 Created`. `Location: /api/v1/showtimes/550e8400-e29b-41d4-a716-446655440000`. 상세 조회와 수정에도 같은 형태를 사용합니다. 실제 요청에서는 발급받은 ID를 사용합니다.

```json
{
  "showtimeId": "550e8400-e29b-41d4-a716-446655440000",
  "movieId": "7",
  "movieTitle": "Demo Movie",
  "theaterName": "Demo Theater",
  "auditoriumName": "Hall 1",
  "startsAt": "2030-06-10T01:00:00Z"
}
```

**MySQL 회차 요청** · [리뷰에서 합의한 등록 필드](https://github.com/seatget-team/seatget/pull/9#issuecomment-8172203352)는 `movieId`, `auditoriumId`, `startsAt`, `price`입니다. 전체 수정도 같은 네 필드를 받습니다. 서버는 `movieId`로 영화 제목을 조회하고 `auditoriumId`로 상영관명과 소속 극장명을 조회합니다.

```json
{"movieId":"7","auditoriumId":"2","startsAt":"2030-06-10T10:00:00+09:00","price":12000}
```

영화와 상영관은 미리 등록합니다. 회차를 만들 때 해당 상영관의 물리 좌석마다 회차별 좌석을 `AVAILABLE`로 생성합니다. 이 초안에서 `price`는 0 이상의 원 단위 정수입니다. 등록·상세·수정 응답에는 `auditoriumId`와 `price`를 포함합니다. 예매용 회차 목록은 기존 필드를 유지합니다.

```json
{"showtimeId":"101","movieId":"7","movieTitle":"Demo Movie","theaterName":"Demo Theater","auditoriumId":"2","auditoriumName":"Hall 1","startsAt":"2030-06-10T01:00:00Z","price":12000}
```

### 물리 좌석 CRUD

상영관 안에서 좌석의 위치를 관리합니다. 예매 상태는 [회차별 좌석 조회](#첫-시연-api)에서 확인합니다.

| 메서드·경로 | 요청 | 성공 응답 |
| --- | --- | --- |
| `POST /auditoriums/{auditoriumId}/seats` | `{"row":"A","number":11}` | `201` 아래 좌석 한 건 |
| `GET /auditoriums/{auditoriumId}/seats` | 상영관 ID | `200` `{"items":[{"seatId":"11","auditoriumId":"2","row":"A","number":11}]}`. 빈 상영관은 `{"items":[]}` |
| `GET /auditoriums/{auditoriumId}/seats/{seatId}` | 상영관·좌석 ID | `200` 아래 좌석 한 건 |
| `PUT /auditoriums/{auditoriumId}/seats/{seatId}` | `{"row":"B","number":11}` | `200` `{"seatId":"11","auditoriumId":"2","row":"B","number":11}` |
| `DELETE /auditoriums/{auditoriumId}/seats/{seatId}` | 상영관·좌석 ID | `204` |

등록 예시의 `Location`은 `/api/v1/auditoriums/2/seats/11`입니다. `row`는 앞뒤 공백을 제거한 뒤 1~10자인 행 이름, `number`는 양의 정수입니다.

```json
{"seatId":"11","auditoriumId":"2","row":"A","number":11}
```

### MySQL 오류와 수정·삭제 제한

| 조건 | 응답 |
| --- | --- |
| 필수 필드 누락, 잘못된 날짜·시각, 좌석 위치나 가격 형식 오류 | `400 INVALID_REQUEST` |
| 참조하는 영화 또는 상영관이 없음 | `404 MOVIE_NOT_FOUND` 또는 `404 AUDITORIUM_NOT_FOUND` |
| 해당 상영관에 요청한 좌석이 없음 | `404 SEAT_NOT_FOUND` |
| 같은 상영관과 시작 시각으로 다른 회차 등록·수정 | `409 SHOWTIME_SLOT_CONFLICT` |
| 같은 상영관에 행과 번호가 같은 다른 좌석 등록·수정 | `409 SEAT_POSITION_CONFLICT` |
| 하나 이상의 회차가 참조하는 물리 좌석에 `PUT` 또는 `DELETE` 요청 | `409 SEAT_IN_USE` |
| 회차에 속한 좌석 중 하나라도 선점 이력이 있을 때 해당 회차에 `PUT` 또는 `DELETE` 요청 | `409 SHOWTIME_IN_USE` |

- **물리 좌석**은 `showtime_seat`에서 참조하면 좌석 상태가 `AVAILABLE`이어도 보호합니다. 새 물리 좌석은 이후 생성하는 회차에 반영합니다.
- **회차**는 [선점 이력](erd.md#seat_hold)을 기준으로 보호합니다. 선점이 만료되거나 반환되어도 이력이 남으므로 수정·삭제 제한은 유지됩니다. 선점과 관리 요청이 겹쳐도 이력을 보존해야 합니다.

**선점 이력이 없는 회차의 배치 처리안** · 회차 삭제 시 회차별 좌석도 함께 삭제합니다. 상영관 변경 시 새 상영관의 좌석으로 다시 구성합니다. 이 두 동작은 추가 검토가 필요합니다.

## 첫 시연 API

| 메서드·경로 | 요청 | 성공 응답 | 주요 오류 |
| --- | --- | --- | --- |
| `GET /api/v1/showtimes` | `date` 필수, `movieId` 선택 | `200` `{ items: [...] }`. 항목은 `showtimeId`, `movieId`, `movieTitle`, `theaterName`, `auditoriumName`, `startsAt`. 결과가 없으면 빈 배열 | `400 INVALID_REQUEST` |
| `GET /api/v1/showtimes/{showtimeId}/seats` | 회차 ID | `200` `{ showtimeId, asOf, seats: [...] }`. 좌석 항목은 `seatId`, `row`, `number`, `status` | `404 SHOWTIME_NOT_FOUND` |
| `POST /api/v1/showtimes/{showtimeId}/holds` | `X-Holder-Id`, `Idempotency-Key`, `{"seatId":"11"}` | `201` `{ holdId, showtimeId, seatId, expiresAt }`. `Location`은 `/api/v1/holds/{holdId}` | `400 INVALID_REQUEST`, `401 HOLDER_REQUIRED`, `404 SHOWTIME_NOT_FOUND` 또는 `SEAT_NOT_FOUND`, `409 SEAT_UNAVAILABLE` 또는 `IDEMPOTENCY_KEY_REUSED` |
| `PUT /api/v1/holds/{holdId}/confirmation` | `X-Holder-Id`, 선점 ID, 본문 없음 | 첫 확정 `201`, 같은 선점의 확정 재요청 `200`. 두 경우 모두 `{ reservationId, showtimeId, seatId, status: "CONFIRMED" }` | `400 INVALID_REQUEST`, `401 HOLDER_REQUIRED`, `404 HOLD_NOT_FOUND`, `409 HOLD_EXPIRED` 또는 `HOLD_NOT_CONFIRMABLE` |

### 정상 예매 예시

**1. 회차 선택** · `GET /api/v1/showtimes?date=2030-06-10&movieId=7` → `200`. 한국 시간 6월 10일 0시부터 다음 날 0시 직전까지 조회합니다. `movieId`를 생략하면 모든 영화의 회차를, 결과가 없으면 `{"items":[]}`를 반환합니다.

```json
{
  "items": [
    {
      "showtimeId": "101",
      "movieId": "7",
      "movieTitle": "Demo Movie",
      "theaterName": "Demo Theater",
      "auditoriumName": "Hall 1",
      "startsAt": "2030-06-10T01:00:00Z"
    }
  ]
}
```

**2. 좌석 선택** · `GET /api/v1/showtimes/101/seats` → `200`, `Cache-Control: no-store`. `asOf`는 좌석 상태를 판정한 DB 시각입니다. 같은 물리 좌석 `11`이 다른 회차에서 이미 확정됐어도 이 회차에서는 선택할 수 있습니다.

```json
{
  "showtimeId": "101",
  "asOf": "2030-06-10T00:00:00.000Z",
  "seats": [
    {"seatId":"11","row":"A","number":11,"status":"AVAILABLE"},
    {"seatId":"12","row":"A","number":12,"status":"HELD"},
    {"seatId":"13","row":"A","number":13,"status":"CONFIRMED"}
  ]
}
```

| `status` | 클라이언트에서의 의미 |
| --- | --- |
| `AVAILABLE` | 선택 가능. DB 상태가 `HELD`이고 `asOf >= expiresAt`이면 정리 전에도 이 상태로 표시하고, 새 선점이 인수할 수 있습니다. |
| `HELD` | 유효한 선점이 있어 선택할 수 없습니다. 좌석 목록에는 소유자나 선점 ID를 노출하지 않습니다. |
| `CONFIRMED` | 예약이 확정됐습니다. |
| `PAYMENT_PENDING` | Mock PG 단계에서만 사용합니다. 결제 확인 중에는 선점 시간이 지나도 선택할 수 없습니다. |

**3. 단일 좌석 선점** · 요청자 A가 `00:00:10.000Z`에 좌석 `11`을 선점합니다. 응답을 받지 못하면 `X-Holder-Id`와 `Idempotency-Key`를 모두 유지해 같은 요청을 다시 보냅니다.

```http
POST /api/v1/showtimes/101/holds HTTP/1.1
Content-Type: application/json
X-Holder-Id: A
Idempotency-Key: demo-hold-01

{"seatId":"11"}
```

`201 Created`, `Location: /api/v1/holds/501`. 유효 시간은 기본 5분입니다.

```json
{
  "holdId": "501",
  "showtimeId": "101",
  "seatId": "11",
  "expiresAt": "2030-06-10T00:05:10.000Z"
}
```

**4. 직접 확정** · A가 만료 전에 선점할 때와 같은 `X-Holder-Id`로 본문 없이 확정을 요청합니다. 첫 성공은 `201`, 같은 선점에 대한 A의 재요청은 `200`이며 본문은 같습니다. 다시 좌석을 조회하면 `11`은 `CONFIRMED`입니다. 직접 확정은 첫 시연 프로필에서만 허용하고 결제 단계에서는 승인 처리 경로에서만 확정합니다.

```http
PUT /api/v1/holds/501/confirmation HTTP/1.1
X-Holder-Id: A
```

```json
{"reservationId":"901","showtimeId":"101","seatId":"11","status":"CONFIRMED"}
```

### 요청자별 오류 예시

B가 A의 선점 `501`로 확정을 요청하면 확정 전후 모두 `404 HOLD_NOT_FOUND`를 받습니다. A의 예약 ID와 선점 상태는 응답에 포함하지 않습니다.

```http
PUT /api/v1/holds/501/confirmation HTTP/1.1
X-Holder-Id: B
```

같은 요청에서 `X-Holder-Id`를 생략하거나 공백만 보내면 선점 조회 전에 `401`을 반환합니다.

```json
{
  "type": "urn:seatget:problem:holder-required",
  "title": "예매 요청자 정보가 필요합니다",
  "status": 401,
  "code": "HOLDER_REQUIRED",
  "detail": "X-Holder-Id 헤더에 예매 요청자를 지정해 주세요."
}
```

### 동시 선점과 재전송

각 행은 독립된 경우입니다. 같은 키의 재전송과 새 좌석 선점 시도를 구분합니다.

| 사전 상태와 요청 순서 | 응답과 검증 기준 |
| --- | --- |
| 빈 좌석 `101/11`에 A와 B가 서로 다른 키로 동시에 선점 요청 | 한 명만 3단계의 `201`을 받습니다. 다른 한 명은 [공통 오류 예시](#공통-규약)의 `409 SEAT_UNAVAILABLE`을 받습니다. 유효한 선점은 한 건입니다. |
| A의 선점은 커밋됐지만 응답을 받지 못해 3단계 요청을 그대로 재전송 | 최초 `201`과 같은 본문 및 `Location`을 반환합니다. `holdId`는 `501`이고 `expiresAt`은 연장되지 않습니다. 같은 요청이 동시에 도착해도 선점은 한 건입니다. |
| A가 성공한 키 `demo-hold-01`로 좌석을 `12`로 바꿔 요청 | `409 IDEMPOTENCY_KEY_REUSED`. 새 선점을 만들지 않습니다. |
| A의 선점이 유효할 때 B가 같은 키 `demo-hold-01`로 같은 좌석 `11`을 요청 | 요청자가 달라 별도 요청으로 처리합니다. B는 `409 SEAT_UNAVAILABLE`을 받고 A의 선점 결과는 받지 않습니다. |
| B가 선점 충돌로 `409`를 받은 뒤, A의 선점이 만료돼 B가 재시도 | 실패로 롤백된 요청의 키는 남지 않습니다. 해당 좌석이 비어 있으면 B는 새 `holdId`로 `201`을 받습니다. |
| 새 키로 존재하지 않는 회차의 좌석을 요청 | `404 SHOWTIME_NOT_FOUND`. 회차가 있고 그 회차에 좌석이 없을 때만 `404 SEAT_NOT_FOUND`입니다. |

### 만료 경계와 확정 재요청

3단계 직후부터 각각 따로 검증합니다. A가 보낸 `PUT /api/v1/holds/501/confirmation`의 **첫 확정** 기준입니다. 만료 시각은 `00:05:10.000Z`이며, 잠금을 얻은 뒤 같은 트랜잭션에서 DB 시각을 다시 확인합니다.

| 판정 시각(UTC)과 상황 | HTTP 응답 | 최종 결과 |
| --- | --- | --- |
| `00:05:09.999`에 유효한 현재 선점 확인 | `201`과 4단계 본문 | 예약 한 건. 뒤늦은 만료 정리도 `CONFIRMED`를 유지 |
| `00:05:10.000`으로 만료 시각과 같음 | `409 HOLD_EXPIRED` | 예약 없음. 재선점 가능 |
| `00:05:10.001`에 최초 확정 요청 | `409 HOLD_EXPIRED` | 정리 작업 실행 여부와 무관하게 예약 없음 |
| `00:05:09.999`에 요청을 시작했지만 잠금 대기 후 `00:05:10.001`에 판정 | `409 HOLD_EXPIRED` | 확정 변경을 롤백하고 예약을 만들지 않음 |
| B가 만료된 좌석을 인수한 뒤 A가 이전 선점으로 확정 요청 | `409 HOLD_EXPIRED` | B의 새 선점을 유지. A의 만료 정리도 B의 선점에 영향 없음 |

만료 오류의 응답 본문은 다음과 같습니다.

```json
{
  "type": "urn:seatget:problem:hold-expired",
  "title": "선점 시간이 지났습니다",
  "status": 409,
  "code": "HOLD_EXPIRED",
  "detail": "좌석 상태를 다시 조회하고 선점해 주세요."
}
```

**같은 선점의 확정 요청이 반복될 때**는 다음 순서로 판단합니다.

1. 본인 선점인지 먼저 확인합니다. B가 A의 확정된 선점으로 요청해도 `404 HOLD_NOT_FOUND`이며 예약 ID를 반환하지 않습니다.
2. A가 이미 확정했다면 원래 만료 시각이 지난 뒤에도 4단계와 같은 `reservationId`와 본문으로 `200`을 반환합니다.
3. 기존 예약이 없으면 위 표를 따릅니다. 반환된 선점 등 만료 외의 이유로 확정할 수 없으면 `409 HOLD_NOT_CONFIRMABLE`입니다.
4. A의 요청 두 건이 경합해 하나가 만료 전에 확정에 성공하면 해당 요청은 `201`을 받습니다. 나머지 요청은 예약을 새로 조회해 `200`과 같은 본문을 받습니다. 둘 다 잠금 대기 중 만료돼 확정에 실패하면 각각 `409 HOLD_EXPIRED`를 받고 예약은 생기지 않습니다.

## 기획안에 포함된 Mock PG 단계

| 메서드·경로 | 요청 | 성공 응답 | 주요 오류 |
| --- | --- | --- | --- |
| `DELETE /api/v1/holds/{holdId}` | `X-Holder-Id`, 선점 ID, 본문 없음 | `204` 선점 반환. 이미 반환되었거나 만료된 본인 선점에도 같은 응답 | `400 INVALID_REQUEST`, `401 HOLDER_REQUIRED`, `404 HOLD_NOT_FOUND`, `409 HOLD_NOT_RELEASABLE` — 결제 확인 중 또는 확정 상태 |
| `POST /api/v1/holds/{holdId}/payments` | `X-Holder-Id`, `Idempotency-Key`, 본문 없음. 결제 금액은 서버가 결정 | `202` `{ paymentId }`. `Location`은 `/api/v1/payments/{paymentId}` | `400 INVALID_REQUEST`, `401 HOLDER_REQUIRED`, `404 HOLD_NOT_FOUND`, `409 HOLD_EXPIRED`, `HOLD_NOT_PAYABLE`, `PAYMENT_ALREADY_EXISTS` 또는 `IDEMPOTENCY_KEY_REUSED` |
| `GET /api/v1/payments/{paymentId}` | `X-Holder-Id`, 결제 ID | `200` `{ paymentId, status, reservationId }`. `reservationId`는 승인 및 예약 확정 시에만 값이 있고, 그 외에는 `null` | `400 INVALID_REQUEST`, `401 HOLDER_REQUIRED`, `404 PAYMENT_NOT_FOUND` |

결제는 선점 한 건당 한 번 접수합니다. 예를 들어 소유자가 `POST /api/v1/holds/501/payments`를 보내 `202`와 `{"paymentId":"701"}`을 받았다면, 같은 키와 요청에는 같은 `202`와 본문을 반환합니다. 다른 키로 같은 선점에 요청하면 `409 PAYMENT_ALREADY_EXISTS`를 반환하고 오류 본문에 `"paymentId":"701"`을 포함합니다. 이 두 경우를 확인한 뒤에 만료(`HOLD_EXPIRED`)와 그 밖의 상태 충돌(`HOLD_NOT_PAYABLE`)을 구분합니다. 결제 실패가 확정돼 좌석이 반환된 뒤 다시 결제하려면 새로 선점합니다.

### 좌석 전이와 결제 결과

| 조건 | 좌석 상태 | 처리 결과 |
| --- | --- | --- |
| 선점 성공 | `AVAILABLE` → `HELD` | 선점 ID와 만료 시각을 발급 |
| 선점 만료 또는 사용자 선점 취소 | `HELD` → `AVAILABLE` | 선점 종료 |
| 유효한 선점으로 결제 접수 | `HELD` → `PAYMENT_PENDING` | `PENDING` |
| 타임아웃·응답 유실·처리 중 | `PAYMENT_PENDING` 유지 | `PENDING` |
| PG 승인 확인 | `PAYMENT_PENDING` → `CONFIRMED` | `APPROVED`, `reservationId` 반환 |
| PG 거절 또는 요청이 전송되지 않았음이 확인됨 | `PAYMENT_PENDING` → `AVAILABLE` | `FAILED` |
| 결과 미확인 결제의 PG 취소 완료 확인 | `PAYMENT_PENDING` → `AVAILABLE` | `CANCELLED` |

1. 결제 접수 시 선점이 유효한 좌석과 해당 선점 이력을 `PAYMENT_PENDING`으로 바꾸고 결제 기록과 고유 주문 번호를 같은 트랜잭션에 저장합니다. 커밋한 뒤 주문 번호로 Mock PG를 호출합니다. 재시작한 서버는 DB의 미완료 결제 기록을 읽어 같은 주문으로 처리를 이어갑니다. Mock PG는 같은 주문 번호로 요청이 반복되면 기존 결제 상태를 반환합니다.
2. 결과를 알 수 없으면 고유 주문 번호로 PG 결과를 재조회합니다. 선점 시간이 지나도 결제 확인 중인 좌석은 유지합니다. 정해진 재조회 한도를 넘기면 PG 취소를 요청하고, 취소 확인 후 좌석을 반환합니다. 취소 결과도 미확인이면 `PENDING`을 유지하며 PG 거래 내역 대사 대상으로 남깁니다. PG 취소가 진행 중일 때 승인 통지가 도착하면 PG 최종 상태를 확인해 전이를 결정합니다.
3. 결제 조회는 DB에 반영된 결과를 반환합니다. Mock PG의 결과 통지와 서버 재조회는 공통 상태 전이를 사용합니다. 승인 처리 시 결제 상태 변경, 예약 생성, 좌석 확정을 한 트랜잭션으로 반영합니다. C2·C3에서 HTTP 통지를 사용할 경우 내부 수신 경로 후보는 `POST /internal/mock-pg/payment-events`입니다. `eventId`, `orderId`, `status`를 받아 결과를 반영했거나 동일 이벤트를 이미 반영한 경우 `204`를 반환합니다.

### 기획안에 포함된 후속 검토

- **확정 후 취소**는 기획안에 있습니다. 취소 가능 시점, 결제 취소와 좌석 반환 순서, PG 취소 실패 시 재처리 정책을 정한 뒤 API 계약을 작성합니다.
- **X2·X3, Y2, C1**에서 대기열, 처리율 제한·과부하 응답, 좌석 변경분 조회·SSE·WebSocket, 상영 정보 갱신을 실험합니다. Y2의 기본 폴링은 좌석 조회 API를 3초마다 호출합니다. 별도 경로나 응답 계약이 필요한지는 각 실험에서 결정합니다.
- **추가로 정할 사항**은 선점 이력이 없는 회차의 상영관 변경·삭제 시 배치 처리, Y1의 만료 직전 결제 처리 정책, Mock PG 재조회 간격 및 한도입니다.

## 계약 검증 항목

| 시나리오 | 기대 결과 |
| --- | --- |
| 물리 좌석 `11`로 회차 `101`과 `102`를 만든 뒤 `101`에서만 선점·확정 | `101`에서 `HELD` → `CONFIRMED`, `102`에서는 계속 `AVAILABLE` |
| MySQL에 회차를 네 필드로 등록한 뒤 상세 조회 | 등록은 `201`, 조회는 `200`. 영화 제목, 상영관명, 극장명이 참조 데이터와 일치 |
| 같은 상영관에 같은 위치의 좌석을 두 번 등록 | 두 번째 요청은 `409 SEAT_POSITION_CONFLICT`. 원래 좌석 유지 |
| 회차에서 `AVAILABLE`로 표시되는 물리 좌석에 각각 `PUT`, `DELETE` 요청 | 둘 다 `409 SEAT_IN_USE`. 좌석 위치와 배치 유지 |
| 선점이 만료되거나 반환된 뒤 해당 회차에 각각 `PUT`, `DELETE` 요청 | 둘 다 `409 SHOWTIME_IN_USE`. 회차, 좌석 배치, 선점 이력 유지 |
| `X-Holder-Id` 없이 회차·좌석 조회 후 선점 요청 | 조회는 `200`, 선점은 `401 HOLDER_REQUIRED`. 선점 이력과 좌석 상태 변화 없음 |
| B가 A의 선점 `501`로 반환·확정·결제 접수를 요청하거나 결제 `701`을 조회 | 선점 ID로 요청하면 `404 HOLD_NOT_FOUND`, 결제 ID로 조회하면 `404 PAYMENT_NOT_FOUND`. A의 데이터 유지 |
| X1 같은 좌석에 서로 다른 주체가 동시에 선점 요청 | `201` 한 건, 나머지 `409 SEAT_UNAVAILABLE`. DB에 유효한 선점 한 건 |
| 선점 응답이 유실되어 같은 키로 재전송 | 동일한 `holdId`와 `expiresAt`. 같은 키로 다른 좌석을 보내면 `409 IDEMPOTENCY_KEY_REUSED` |
| Y1 선점 만료 처리와 확정 또는 결제 시작이 경합 | 만료 뒤의 첫 확정·결제 접수는 `409 HOLD_EXPIRED`. 결제가 유효 시간에 접수됐다면 만료 처리 이후에도 `PAYMENT_PENDING` 유지 |
| 같은 선점의 첫 확정 성공 후 소유자가 확정 요청 재전송 | 응답의 `reservationId`가 같고 DB에 예약 한 건 |
| C2 PG 승인 응답 유실 직후 결제 요청 재전송 | 동일 `paymentId`. 결과 확인 전 좌석은 `PAYMENT_PENDING`, 승인 확인 후 예약과 결제는 각각 한 건 |
| C3 같은 통지 재전송 또는 통지와 결과 재조회가 경합 | 확정 전이 한 번, `reservationId` 한 개 |
| C4 결제 접수 커밋 직후 또는 PG 승인 직후 서버 재시작 | DB의 주문 번호로 복구하고 같은 결제와 예약을 중복 생성하지 않음 |

## 확장 고려

| API 후보 | 검토 계기 |
| --- | --- |
| 회원가입·로그인·세션 | 실제 사용자가 계정으로 자신의 예매에 접근할 때 |
| 영화 카탈로그·영화 상세 조회 | 회차 선택 전에 영화 검색, 상세 정보, 상영관 탐색이 필요할 때 |
| 복수 좌석 일괄 선점 | 한 예매에서 인접 좌석을 고르고 전부 성공 또는 전부 실패하는 정책이 필요할 때 |
| 내 예약 목록·상세, 티켓 발급 | 결과 화면을 떠난 뒤 예약을 다시 찾거나 입장 확인에 사용할 때 |
| 영화·상영관·회차 운영 관리 | 실험 데이터 외에 운영자가 상영 편성과 좌석을 관리할 때 |
