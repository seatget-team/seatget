# 데이터 모델과 ERD

- 관련 이슈: #4
- 상태 전이와 불변식: [좌석 상태 모델](state-model.md)
- 결정 근거: [ADR 0002](adr/0002-showtime-seat-model.md)

테이블과 컬럼 이름은 API 명세에서 쓰는 용어(showtime, auditorium, hold)를 따릅니다. DB는 MySQL을 기준으로 합니다. 첫 시연에서는 `payment`를 뺀 나머지 테이블을 사용합니다. 선점 응답이 유실되면 같은 `Idempotency-Key`로 다시 요청하므로 `idempotency_record`도 첫 시연에 포함하고, `payment`만 Mock PG 단계에 대비해 미리 정의해 둡니다.

## ERD

```mermaid
erDiagram
    movie ||--o{ showtime : "상영"
    theater ||--o{ auditorium : "보유"
    auditorium ||--o{ seat : "배치"
    auditorium ||--o{ showtime : "편성"
    showtime ||--o{ showtime_seat : "회차별 좌석"
    seat ||--o{ showtime_seat : "회차마다 한 행"
    showtime_seat ||--o{ seat_hold : "선점 이력"
    showtime_seat |o--o| seat_hold : "현재 선점(current_hold_id)"
    seat_hold ||--o| reservation : "확정"
    seat_hold ||--o| payment : "결제"

    movie {
        bigint id PK
        varchar title
        int running_minutes
    }
    theater {
        bigint id PK
        varchar name
    }
    auditorium {
        bigint id PK
        bigint theater_id FK
        varchar name
    }
    seat {
        bigint id PK
        bigint auditorium_id FK
        varchar row_label
        int seat_number
    }
    showtime {
        bigint id PK
        bigint movie_id FK
        bigint auditorium_id FK
        datetime starts_at
        int price
    }
    showtime_seat {
        bigint id PK
        bigint showtime_id FK
        bigint seat_id FK
        varchar status
        bigint current_hold_id "논리 참조"
        datetime hold_expires_at
        bigint version
        datetime updated_at
    }
    seat_hold {
        bigint id PK
        bigint showtime_seat_id "논리 참조"
        varchar holder_id
        varchar status
        datetime expires_at
        datetime created_at
        datetime ended_at
    }
    reservation {
        bigint id PK
        bigint hold_id FK,UK
        varchar holder_id
        varchar status
        datetime confirmed_at
    }
    payment {
        bigint id PK
        bigint hold_id FK,UK
        varchar order_id UK
        int amount
        varchar status
        varchar pg_transaction_id
        int check_count
        datetime next_check_at
        datetime requested_at
        datetime updated_at
    }
    idempotency_record {
        bigint id PK
        varchar holder_id
        varchar operation
        varchar idempotency_key
        varchar request_hash
        int response_status
        text response_body
        datetime created_at
    }
```

### 카디널리티

| 관계 | 카디널리티 | 의미 |
| --- | --- | --- |
| auditorium : seat | 1 : N | 상영관에 배치된 물리 좌석 |
| showtime : showtime_seat | 1 : N | 회차를 만들 때 상영관 좌석 수만큼 미리 생성 |
| seat : showtime_seat | 1 : N | 같은 물리 좌석이 회차마다 한 행씩 존재 |
| showtime_seat : seat_hold | 1 : N | 선점할 때마다 이력이 쌓임 |
| showtime_seat : seat_hold (현재) | 1 : 0..1 | `current_hold_id`가 가리키는 선점만 유효 |
| seat_hold : reservation | 1 : 0..1 | 선점 한 건으로 만들 수 있는 예약은 최대 한 건 |
| seat_hold : payment | 1 : 0..1 | 선점 한 건에 결제는 최대 한 건 |

## 공통 규칙

| 항목 | 규칙 |
| --- | --- |
| 시각 | `DATETIME(3)`에 UTC로 저장합니다. DB에 연결할 때 `time_zone = '+00:00'`으로 고정하고, 만료 여부는 DB의 `NOW(3)`로 판단합니다. 서버를 여러 대 띄워도(C4) 기준 시계가 하나라서 판단이 어긋나지 않습니다. |
| ID | DB는 `BIGINT AUTO_INCREMENT`, API는 문자열을 씁니다. 변환은 API 계층에서 합니다. |
| 상태 값 | `VARCHAR(30)` 문자열로 저장합니다. 상태가 늘어나도 스키마를 바꾸지 않도록 `ENUM`은 쓰지 않습니다. |
| 이력 | 선점·예약·결제 행은 삭제하지 않고, 상태 값으로 종료를 표시합니다. |

## 테이블 정의

### 기본 정보

거의 바뀌지 않는 정보라 C1 캐시 실험에서 캐시 대상으로 씁니다.

```sql
CREATE TABLE movie (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    title           VARCHAR(200) NOT NULL,
    running_minutes INT          NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE theater (
    id   BIGINT       NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE auditorium (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    theater_id BIGINT       NOT NULL,
    name       VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_auditorium_theater FOREIGN KEY (theater_id) REFERENCES theater (id)
);

CREATE TABLE seat (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    auditorium_id BIGINT      NOT NULL,
    row_label     VARCHAR(10) NOT NULL,
    seat_number   INT         NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_seat_position (auditorium_id, row_label, seat_number),
    CONSTRAINT fk_seat_auditorium FOREIGN KEY (auditorium_id) REFERENCES auditorium (id)
);

CREATE TABLE showtime (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    movie_id      BIGINT      NOT NULL,
    auditorium_id BIGINT      NOT NULL,
    starts_at     DATETIME(3) NOT NULL,
    price         INT         NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_showtime_slot (auditorium_id, starts_at),
    KEY idx_showtime_starts_at (starts_at),
    CONSTRAINT fk_showtime_movie FOREIGN KEY (movie_id) REFERENCES movie (id),
    CONSTRAINT fk_showtime_auditorium FOREIGN KEY (auditorium_id) REFERENCES auditorium (id)
);
```

| 제약·인덱스 | 이유 |
| --- | --- |
| `seat (auditorium_id, row_label, seat_number)` UNIQUE | 같은 상영관에 같은 위치의 좌석이 두 번 생기지 않게 합니다. |
| `showtime (auditorium_id, starts_at)` UNIQUE | 같은 상영관에서 같은 시각에 회차가 겹치지 않게 합니다. |
| `showtime (starts_at)` | `GET /showtimes?date=`로 날짜별 회차를 조회할 때 씁니다. |

### showtime_seat

회차별 좌석의 현재 상태를 담는 테이블입니다. 좌석 상태는 이 행 하나만 보고 판단하고, 동시성 실험(X1, Y1)도 대부분 이 행을 두고 일어납니다.

```sql
CREATE TABLE showtime_seat (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    showtime_id     BIGINT      NOT NULL,
    seat_id         BIGINT      NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    current_hold_id BIGINT      NULL,
    hold_expires_at DATETIME(3) NULL,
    version         BIGINT      NOT NULL DEFAULT 0,
    updated_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_showtime_seat (showtime_id, seat_id),
    KEY idx_showtime_seat_status (showtime_id, status, seat_id),
    KEY idx_showtime_seat_current_hold (current_hold_id),
    KEY idx_showtime_seat_expiry (status, hold_expires_at),
    CONSTRAINT fk_showtime_seat_showtime FOREIGN KEY (showtime_id) REFERENCES showtime (id),
    CONSTRAINT fk_showtime_seat_seat FOREIGN KEY (seat_id) REFERENCES seat (id)
);
```

| 컬럼 | 설명 |
| --- | --- |
| status | `AVAILABLE` / `HELD` / `PAYMENT_PENDING` / `CONFIRMED` |
| current_hold_id | 지금 이 좌석을 잡고 있는 선점입니다. 없으면 `NULL`입니다. |
| hold_expires_at | 현재 선점의 만료 시각으로, `seat_hold.expires_at`과 같은 값입니다. |
| version | 상태가 바뀔 때마다 1씩 올라갑니다. X1에서 낙관적 락을 비교하거나, Y2에서 늦게 도착한 변경을 걸러낼 때 씁니다. |

| 제약·인덱스 | 이유 |
| --- | --- |
| `(showtime_id, seat_id)` UNIQUE | 한 회차의 한 좌석은 행 하나뿐입니다. 이 행에 조건부 UPDATE를 걸어 I1을 지킵니다. |
| `(showtime_id, status, seat_id)` | 회차별 좌석을 조회할 때 씁니다. |
| `(current_hold_id)` | 반환·결제·확정 요청에서 `WHERE current_hold_id = :holdId`로 좌석을 찾을 때 씁니다. |
| `(status, hold_expires_at)` | 만료 정리 배치가 만료된 `HELD` 좌석을 찾을 때 씁니다. |

`hold_expires_at`은 `seat_hold.expires_at`과 같은 값이지만 일부러 한 번 더 둡니다. 선점을 인수하거나 결제를 시작할 때 "상태 + 만료 시각"을 다른 테이블을 읽지 않고 이 행 하나의 UPDATE로 확인하기 위해서입니다. 두 값은 선점할 때 같은 트랜잭션에서 같은 값으로 저장합니다. ([ADR 0002](adr/0002-showtime-seat-model.md))

### seat_hold

선점할 때마다 한 행씩 쌓입니다. API의 `holdId`가 이 테이블의 ID입니다. 만료되거나 반환되어도 지우지 않고 이력으로 남깁니다.

```sql
CREATE TABLE seat_hold (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    showtime_seat_id BIGINT      NOT NULL,
    holder_id        VARCHAR(64) NOT NULL,
    status           VARCHAR(30) NOT NULL DEFAULT 'HELD',
    expires_at       DATETIME(3) NOT NULL,
    created_at       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ended_at         DATETIME(3) NULL,
    PRIMARY KEY (id),
    KEY idx_seat_hold_seat_status (showtime_seat_id, status),
    KEY idx_seat_hold_holder (holder_id)
);
```

| 컬럼 | 설명 |
| --- | --- |
| holder_id | 서버가 확인한 실험용 예매 주체입니다. |
| status | `HELD` / `PAYMENT_PENDING` / `CONFIRMED` / `RELEASED`(사용자 반환) / `EXPIRED` / `PAYMENT_FAILED` |
| expires_at | 선점 만료 시각입니다. API의 `expiresAt`으로 내려갑니다. |
| ended_at | 반환·만료·결제 실패로 선점이 끝난 시각입니다. |

| 제약·인덱스 | 이유 |
| --- | --- |
| `(showtime_seat_id, status)` | 좌석별 선점 이력을 조회하고, 인수할 때 이전 선점을 종료하는 데 씁니다. |
| `(holder_id)` | 소유자를 확인하고 본인 선점을 조회할 때 씁니다. |

`showtime_seat_id`와 `showtime_seat.current_hold_id`에는 **FK 제약을 걸지 않고 인덱스만** 둡니다. InnoDB는 FK를 검사할 때 부모 행에 공유 잠금을 겁니다. 그래서 선점 트랜잭션에서 `seat_hold`를 INSERT한 뒤 같은 `showtime_seat` 행을 UPDATE하면, 동시에 들어온 요청끼리 서로를 기다리는 교착 상태가 생길 수 있습니다. 동시성 실험의 잠금 측정에 FK 잠금이 섞이지 않도록, 이 두 참조는 애플리케이션에서 보장합니다. ([ADR 0002](adr/0002-showtime-seat-model.md))

**유효한 선점**은 `seat_hold.status = 'HELD'`인 행이 아니라 **`showtime_seat.current_hold_id`가 가리키는 행**입니다. 만료된 선점을 배치가 정리하기 전에 다른 요청이 인수하면 `HELD` 이력이 잠깐 두 건이 될 수 있어서, 판단 기준을 좌석 행 하나로 정해 둡니다.

### reservation

예약이 확정될 때만 생깁니다. API의 `reservationId`가 이 테이블의 ID입니다.

```sql
CREATE TABLE reservation (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    hold_id      BIGINT      NOT NULL,
    holder_id    VARCHAR(64) NOT NULL,
    status       VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED',
    confirmed_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_reservation_hold (hold_id),
    KEY idx_reservation_holder (holder_id),
    CONSTRAINT fk_reservation_hold FOREIGN KEY (hold_id) REFERENCES seat_hold (id)
);
```

| 컬럼 | 설명 |
| --- | --- |
| status | 지금은 `CONFIRMED`만 씁니다. 확정 후 취소 정책이 정해지면 `CANCELLED`를 추가합니다. |
| confirmed_at | 예약이 확정된 시각입니다. |

| 제약 | 이유 |
| --- | --- |
| `hold_id` UNIQUE | 확정 요청이 재전송되거나 결제 통지와 재조회가 겹쳐도 예약은 한 건만 생깁니다(I3). 재요청에는 이미 만든 예약을 그대로 돌려줍니다. |

### payment (Mock PG 단계)

결제를 접수할 때 PG를 호출하기 전에 먼저 저장합니다(I4, I5). API의 `paymentId`가 이 테이블의 ID입니다.

```sql
CREATE TABLE payment (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    hold_id           BIGINT       NOT NULL,
    order_id          VARCHAR(64)  NOT NULL,
    amount            INT          NOT NULL,
    status            VARCHAR(30)  NOT NULL DEFAULT 'REQUESTED',
    pg_transaction_id VARCHAR(100) NULL,
    check_count       INT          NOT NULL DEFAULT 0,
    next_check_at     DATETIME(3)  NULL,
    requested_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_hold (hold_id),
    UNIQUE KEY uk_payment_order (order_id),
    KEY idx_payment_recheck (status, next_check_at),
    CONSTRAINT fk_payment_hold FOREIGN KEY (hold_id) REFERENCES seat_hold (id)
);
```

| 컬럼 | 설명 |
| --- | --- |
| order_id | 서버가 만드는 주문 번호입니다. Mock PG 요청, 재조회, 통지에서 같은 결제를 찾는 키로 씁니다. |
| amount | 결제 금액입니다. 서버가 회차 가격으로 정합니다. |
| pg_transaction_id | PG 거래 번호입니다. 결과를 모르면 `NULL`입니다. |
| check_count, next_check_at | PG 재조회 횟수와 다음 재조회 시각입니다. 서버가 재시작된 뒤 이어서 처리할 결제를 이 값으로 찾습니다(I5). |

| 제약·인덱스 | 이유 |
| --- | --- |
| `hold_id` UNIQUE | 선점 하나에 결제는 하나만 생깁니다(`PAYMENT_ALREADY_EXISTS`). |
| `order_id` UNIQUE | 같은 주문으로 결제가 두 번 생기지 않게 합니다. |
| `(status, next_check_at)` | 재조회할 결제를 찾을 때 씁니다. |

결제 상태는 내부에서 더 세분화해 저장하고, API에는 네 가지만 보여 줍니다.

| 내부 상태 | 뜻 | API | 좌석 |
| --- | --- | --- | --- |
| REQUESTED | PG 호출 직전 | PENDING | PAYMENT_PENDING |
| UNKNOWN | 결과를 몰라 재조회하는 중 | PENDING | PAYMENT_PENDING |
| CANCEL_REQUESTED | 재조회 한도를 넘겨 PG에 취소를 요청함 | PENDING | PAYMENT_PENDING |
| NEEDS_REVIEW | 취소 결과도 확인되지 않아 대사 대상으로 남김 | PENDING | PAYMENT_PENDING |
| APPROVED | 승인 | APPROVED | CONFIRMED |
| FAILED | 실패 확정 | FAILED | AVAILABLE |
| CANCELLED | 취소 확인 | CANCELLED | AVAILABLE |

### idempotency_record

API 명세의 "키와 결과를 도메인 변경과 함께 DB에 저장"을 맡는 테이블입니다. 선점과 결제 접수에서 사용합니다.

```sql
CREATE TABLE idempotency_record (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    holder_id       VARCHAR(64)  NOT NULL,
    operation       VARCHAR(30)  NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    response_status INT          NULL,
    response_body   TEXT         NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_idempotency (holder_id, operation, idempotency_key)
);
```

| 컬럼 | 설명 |
| --- | --- |
| operation | `CREATE_HOLD`, `CREATE_PAYMENT` 같은 API 동작입니다. |
| request_hash | 요청 경로와 본문의 SHA-256 해시입니다. 키는 같은데 내용이 다르면 `409 IDEMPOTENCY_KEY_REUSED`를 돌려줍니다. |
| response_status, response_body | 처음 보낸 응답입니다. 같은 요청이 다시 오면 이 값을 그대로 돌려줍니다. 키는 트랜잭션을 시작할 때 먼저 저장하고 응답은 커밋 직전에 채우기 때문에 `NULL`을 허용합니다. |

| 제약 | 이유 |
| --- | --- |
| `(holder_id, operation, idempotency_key)` UNIQUE | 같은 키가 동시에 들어와도 한 건만 저장됩니다. |

도메인 변경과 같은 트랜잭션에서 저장해야, 서버가 재시작된 뒤 재전송이 와도 한 번만 반영됩니다.

## 나중에 추가할 수 있는 테이블

| 테이블 | 시점 | 용도 |
| --- | --- | --- |
| processed_event | C2·C3에서 통지를 받을 때 | `eventId`를 저장해 같은 통지를 한 번만 반영(Inbox) |
| outbox_event | C2, C4에서 필요해지면 | 상태 변경과 이벤트를 같은 트랜잭션에 저장 |
| showtime_inventory | X2, C1에서 필요해지면 | 회차별 잔여석 집계 |
| member | 로그인을 붙일 때 | 지금은 `holder_id` 문자열만 사용 |
