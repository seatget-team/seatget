# 좌석 상태 모델

- 관련 이슈: #4, #6
- 테이블 정의: [데이터 모델과 ERD](erd.md)
- 결정 근거: [ADR 0005](adr/0005-showtime-seat-model.md)

좌석 상태가 어떻게 바뀌는지, 어떤 구현을 쓰든 지켜야 하는 규칙(I1~I5), 선점 만료를 판단하는 기준, 그리고 요청이 경합할 때 어떤 행을 읽고 바꾸며 트랜잭션을 어디까지 묶는지 정리합니다.

## 불변식

기획안에서 정한 규칙입니다. 어떤 기법을 쓰든 지켜야 하고, 하나라도 깨지면 성능과 관계없이 실패로 봅니다.

| | 규칙 | 이 모델에서 지키는 방법 |
| --- | --- | --- |
| I1 | 한 좌석을 동시에 두 명이 선점할 수 없습니다. | `showtime_seat (showtime_id, seat_id)` UNIQUE와 현재 상태를 조건에 건 UPDATE로 지킵니다. 유효한 선점은 `current_hold_id`가 가리키는 선점 하나입니다. |
| I2 | 예약은 승인된 결제가 있을 때만 확정됩니다. | 결제 단계에서는 승인 처리 경로에서만 `reservation`을 만듭니다. 첫 시연의 직접 확정은 결제 없이 확정하므로, API 명세대로 시연 프로필에서만 씁니다. |
| I3 | 같은 결제 이벤트가 여러 번 들어와도 예약은 한 번만 확정됩니다. | 승인 처리에서 `payment` 조건부 UPDATE가 1행인 요청만 진행하고, `reservation.hold_id` UNIQUE로 한 번 더 막습니다. 확정 재요청에도 같은 제약이 적용됩니다. |
| I4 | 결과를 알 수 없는 결제를 바로 실패로 처리하지 않습니다. | PG 호출 전에 `payment`를 `REQUESTED`로 저장하고, 결과를 모르면 `UNKNOWN`으로 두고 재조회합니다. 그동안 좌석은 `PAYMENT_PENDING`으로 유지하고, 만료 정리도 이 상태를 건드리지 않습니다. |
| I5 | 서버가 재시작돼도 DB에 남은 상태만으로 복구할 수 있습니다. | 좌석·선점·결제 상태와 멱등 키를 모두 DB에 두고 도메인 변경과 같은 트랜잭션에 저장합니다. 미완료 결제는 `(status, next_check_at)`으로 찾아 같은 `order_id`로 이어서 처리합니다. |

## 좌석 상태

좌석의 현재 상태는 `showtime_seat.status`입니다.

```mermaid
stateDiagram-v2
    [*] --> AVAILABLE : 회차 생성
    AVAILABLE --> HELD : 선점
    HELD --> HELD : 만료된 선점을 다른 요청이 인수
    HELD --> AVAILABLE : 반환 / 만료 정리
    HELD --> CONFIRMED : 직접 확정 (첫 시연)
    HELD --> PAYMENT_PENDING : 결제 접수 (만료 전)
    PAYMENT_PENDING --> CONFIRMED : PG 승인 확인
    PAYMENT_PENDING --> AVAILABLE : PG 거절 / 취소 확인
```

| 상태 | 뜻 | 조회 API에 보이는 상태 |
| --- | --- | --- |
| AVAILABLE | 빈 좌석입니다. | AVAILABLE |
| HELD | 선점된 좌석입니다. 만료 시각이 지나면 조회에서는 빈 좌석으로 보이고, 다른 요청이 인수할 수 있습니다. | 만료 전에는 HELD, 만료 후에는 AVAILABLE |
| PAYMENT_PENDING | 결제를 확인하는 중입니다. 선점 시간이 지나도 유지됩니다. | PAYMENT_PENDING |
| CONFIRMED | 예약이 확정된 좌석입니다. | CONFIRMED |

선점 이력(`seat_hold.status`)은 `HELD` / `PAYMENT_PENDING` / `CONFIRMED` / `RELEASED` / `EXPIRED` / `PAYMENT_FAILED`이고, 좌석 상태를 바꾸는 트랜잭션 안에서 함께 바꿉니다.

## 만료 판단 기준

- 만료 시각은 선점 트랜잭션을 시작할 때 DB에서 `NOW(3)`을 한 번 읽고 선점 시간을 더해 계산합니다. 같은 값을 `seat_hold.expires_at`과 `showtime_seat.hold_expires_at`에 함께 저장합니다. 선점 시간은 기본 5분이고, 실험에서는 10초까지 줄일 수 있습니다.
- **판정 시각이 `expires_at`보다 앞서면 유효**하고, 같거나 늦으면 만료입니다. API 명세와 같은 기준입니다.
- 판정 시각은 서버 시계가 아니라 DB의 `NOW(3)`을 씁니다.
- **판정 시각은 잠금을 얻은 뒤 상태를 바꾸는 시점입니다.** API 명세의 "쓰기 요청은 변경 시점에 판단"과 같은 기준입니다.
- MySQL의 `NOW()`는 문장이 시작된 시각을 돌려줍니다. 그래서 조건부 UPDATE의 `NOW(3)`만으로는, 만료 직전에 시작해 잠금을 기다리다 만료 뒤에 잠금을 얻은 요청도 통과할 수 있습니다. 이를 막기 위해 확정과 결제 접수는 UPDATE가 1행이면 같은 트랜잭션에서 **새 문장으로 `NOW(3)`을 다시 읽어** 만료 시각과 비교하고, 만료됐으면 롤백한 뒤 `409 HOLD_EXPIRED`를 돌려줍니다. (시나리오 2)
- 만료된 `HELD`는 배치가 정리하기 전이라도 만료된 것으로 봅니다. 조회에서는 빈 좌석으로 보여 주고, 선점 요청은 바로 인수할 수 있습니다.
- 만료된 선점으로 결제를 시작하거나 확정하면 API 명세대로 `409 HOLD_EXPIRED`를 돌려줍니다. 선점이 끝나기 직전에 결제를 시작한 경우의 최종 처리 규칙은 Y1 실험 결과를 보고 정합니다.

## 요청 주체

선점과 예약은 모두 "누가 요청했는지"를 기준으로 소유자를 판단합니다. 첫 시연에는 로그인이 없으므로 실험용 요청 헤더로 예매 주체를 구분합니다.

- 예매 주체는 요청 헤더 `X-Holder-Id`로 받습니다. 앞뒤 공백을 제거한 뒤 1~64자 문자열이어야 합니다. k6 같은 부하 도구에서는 가상 사용자마다 다른 값을 넣습니다.
- 선점 생성·반환, 예약 확정, 결제 접수·조회에는 이 헤더가 필요합니다. 없거나 비어 있으면 `401 HOLDER_REQUIRED`를 돌려줍니다. 회차·좌석 조회에는 필요하지 않습니다.
- 선점을 만들 때 이 값을 `seat_hold.holder_id`에 저장하고, 확정하면 `reservation.holder_id`에도 같은 값을 저장합니다.
- 선점 ID로 들어오는 요청은 헤더 값과 `seat_hold.holder_id`를 비교합니다. 선점이 없거나 다른 주체의 선점이면 똑같이 `404 HOLD_NOT_FOUND`를 돌려줘서, 다른 사람의 선점이 있는지조차 알 수 없게 합니다.
- 멱등 키는 `(holder_id, operation, idempotency_key)` 단위로 구분하므로, 다른 주체가 같은 키 문자열을 써도 서로 영향을 주지 않습니다.
- 좌석 조회 응답에는 선점 소유자나 선점 ID를 노출하지 않습니다.
- 이 헤더는 서버가 값을 검증하지 않는 실험용 방식입니다. 로그인을 붙이면 헤더 대신 인증 정보에서 주체를 꺼내도록 이 부분만 바꿉니다.

## 상태 변경 방식

상태는 모두 **현재 상태를 조건에 건 UPDATE**로 바꿉니다. 바뀐 행이 0개면 다른 요청이 먼저 바꾼 것이므로, 롤백하고 409를 돌려줍니다. 같은 `showtime_seat` 행을 바꾸려는 트랜잭션들은 InnoDB 행 잠금 때문에 차례로 실행되고, 뒤에 실행된 UPDATE는 앞선 트랜잭션이 커밋한 값을 다시 읽어서 조건을 판단합니다.

**선점 ID로 들어오는 요청은 소유자부터 확인합니다.** 반환, 확정, 결제 접수는 다른 처리보다 먼저 `holdId`로 `seat_hold`를 조회해 `holder_id`가 요청자와 같은지 확인합니다. 선점이 없거나 다른 사람의 선점이면 `404 HOLD_NOT_FOUND`를 돌려줍니다. 아래 표의 응답은 모두 이 확인을 통과한 뒤의 결과입니다.

| 동작 | API | 좌석 상태 | 0행일 때 |
| --- | --- | --- | --- |
| 선점 | `POST /showtimes/{id}/holds` | AVAILABLE 또는 만료된 HELD → HELD | `409 SEAT_UNAVAILABLE` |
| 선점 반환 | `DELETE /holds/{id}` | HELD → AVAILABLE | 이미 끝난 본인 선점이면 `204`, 결제 중이거나 확정됐으면 `409 HOLD_NOT_RELEASABLE` |
| 직접 확정 | `PUT /holds/{id}/confirmation` | HELD → CONFIRMED | 기존 예약이 있으면 `200`, 없으면 `409 HOLD_EXPIRED` 또는 `HOLD_NOT_CONFIRMABLE` |
| 만료 정리 | 배치 | 만료된 HELD → AVAILABLE | 건너뜀 |
| 결제 접수 | `POST /holds/{id}/payments` | HELD → PAYMENT_PENDING | 아래 순서로 구분 |
| 승인 처리 | 통지와 재조회 공통 | PAYMENT_PENDING → CONFIRMED | 이미 처리된 결제 |

결제 접수가 0행이면 이 순서로 응답을 정합니다.

1. 같은 키, 같은 요청의 재전송은 멱등 키 단계에서 걸러져 처음 응답(`202`, `paymentId`)을 그대로 돌려줍니다. 그래서 UPDATE까지 오지 않습니다.
2. 다른 키로 들어왔는데 이 선점에 이미 결제가 있으면 `409 PAYMENT_ALREADY_EXISTS`와 기존 `paymentId`를 돌려줍니다.
3. 선점이 만료됐으면 `409 HOLD_EXPIRED`를 돌려줍니다.
4. 그 밖의 경우(반환·확정된 선점 등)는 `409 HOLD_NOT_PAYABLE`을 돌려줍니다.

## 정상 예매와 주요 예외

회차 `101`의 좌석 `11`, 요청자 A와 B를 기준으로 한 기대 결과입니다. 각 행은 독립된 경우이고, 자세한 처리 순서는 아래 경합 시나리오와 API 명세(#9)를 따릅니다.

| 사전 상태 | 요청 | 기대 결과 |
| --- | --- | --- |
| 좌석이 `AVAILABLE` | A가 선점 | `201`. `holdId`와 `expiresAt` 발급, 좌석 `HELD` |
| A의 선점이 유효 | A가 확정 | `201`. 예약 한 건 생성, 좌석 `CONFIRMED` |
| A가 이미 확정함 | A가 같은 확정을 재요청 | `200`. 같은 `reservationId`, 예약은 한 건 |
| 좌석이 `AVAILABLE` | A와 B가 다른 키로 동시에 선점 | 한 명만 `201`, 다른 한 명은 `409 SEAT_UNAVAILABLE`. 유효한 선점은 한 건 |
| A의 선점 응답이 유실됨 | A가 같은 `Idempotency-Key`로 재전송 | 처음과 같은 `201`, `holdId`, `expiresAt`. 만료 시각은 연장되지 않음 |
| A의 선점이 만료됐고 아직 정리 전 | B가 선점 | `201`. B가 좌석을 인수하고 A의 선점은 `EXPIRED` |
| A의 선점이 만료됨 | A가 확정 | `409 HOLD_EXPIRED`. 예약 없음 |
| A의 선점이 유효했지만 잠금을 기다리는 사이 만료 | A가 확정 | `409 HOLD_EXPIRED`. 잠금을 얻은 뒤 판정 (시나리오 2) |
| A의 선점이 유효 | B가 A의 `holdId`로 확정 | `404 HOLD_NOT_FOUND`. A의 선점은 그대로 |
| - | `X-Holder-Id` 없이 선점 또는 확정 | `401 HOLDER_REQUIRED` |
| 회차 `999`가 없음 | A가 선점 | `404 SHOWTIME_NOT_FOUND` |

## 경합 시나리오

이슈 #4에서 요구한 세 가지 경합 상황에서 읽고 바꾸는 행과 트랜잭션 범위입니다.

### 1. 같은 좌석에 동시 선점 (X1)

| 단계 | 쿼리 | 읽는 행 | 바꾸는 행 |
| --- | --- | --- | --- |
| 트랜잭션 전 | 회차가 없으면 `404 SHOWTIME_NOT_FOUND`, 회차는 있는데 그 좌석이 없으면 `404 SEAT_NOT_FOUND` | `showtime` 1행, `showtime_seat` 1행 (잠금 없음) | - |
| BEGIN | | | |
| ① | 멱등 키 저장 | - | `idempotency_record` 1행 INSERT |
| ② | 선점 이력 생성 | - | `seat_hold` 1행 INSERT |
| ③ | 좌석 조건부 UPDATE | `showtime_seat` 1행 (배타 잠금) | `showtime_seat` 1행 |
| ④ | 만료된 선점을 인수했다면 이전 선점 종료 | - | 이전 `seat_hold` 행 |
| COMMIT | ③이 0행이면 롤백하고 `409 SEAT_UNAVAILABLE` | | |

```sql
-- ③ 좌석 선점
UPDATE showtime_seat
SET status = 'HELD', current_hold_id = :holdId,
    hold_expires_at = :expiresAt, version = version + 1
WHERE id = :showtimeSeatId
  AND (status = 'AVAILABLE'
       OR (status = 'HELD' AND hold_expires_at <= NOW(3)));

-- ④ 만료된 선점을 인수한 경우, 배치가 정리하기 전이라 남아 있던 이전 선점을 종료
UPDATE seat_hold
SET status = 'EXPIRED', ended_at = NOW(3)
WHERE showtime_seat_id = :showtimeSeatId
  AND status = 'HELD' AND id <> :holdId;
```

- 동시에 들어온 요청은 ③에서 같은 행의 잠금을 기다립니다. 먼저 커밋한 요청만 1행을 바꾸고, 나머지는 `HELD`로 바뀐 값을 다시 읽어 0행이 됩니다. 진 요청의 ①②는 롤백되어 남지 않습니다.
- `seat_hold.showtime_seat_id`에 FK 제약이 있으면 ②에서 부모 행에 공유 잠금이 걸리고, 두 요청이 ③에서 서로를 기다리는 교착 상태가 생깁니다. 그래서 이 참조에는 FK를 두지 않습니다. ([ADR 0005](adr/0005-showtime-seat-model.md))
- ①에서는 키를 먼저 저장하고, 응답은 커밋 직전에 같은 행에 채웁니다. 같은 키가 동시에 들어오면 뒤의 요청은 ①에서 고유 키 잠금을 기다리다가, 앞 요청이 커밋되면 UNIQUE 위반으로 걸러지고 저장된 응답을 그대로 받습니다. 해시가 다르면 `409 IDEMPOTENCY_KEY_REUSED`입니다. 앞 요청이 409로 롤백되면 키도 함께 사라지므로, 재전송은 새 요청으로 처리됩니다.

### 2. 선점 만료와 확정·결제 시작의 경합 (Y1)

**직접 확정**

| 단계 | 쿼리 | 읽는 행 | 바꾸는 행 |
| --- | --- | --- | --- |
| BEGIN | | | |
| ① | 좌석 조건부 UPDATE | `showtime_seat` 1행 (배타 잠금) | `showtime_seat` 1행 |
| ①-1 | 잠금을 얻은 뒤 만료 시각 재확인 | `showtime_seat` 1행 (이미 잠금 보유) | - |
| ② | 선점 이력 확정 | - | `seat_hold` 1행 |
| ③ | 예약 생성 | - | `reservation` 1행 INSERT |
| COMMIT | ①이 0행이면 롤백하고 원인을 판단 (시나리오 3). ①-1에서 만료면 롤백하고 `409 HOLD_EXPIRED` | | |

```sql
-- ① 만료되지 않은 현재 선점만 확정
UPDATE showtime_seat
SET status = 'CONFIRMED', version = version + 1
WHERE current_hold_id = :holdId AND status = 'HELD'
  AND hold_expires_at > NOW(3);

-- ①-1 1행일 때, 새 문장으로 잠금을 얻은 뒤의 시각과 비교
SELECT NOW(3) < hold_expires_at AS still_valid
FROM showtime_seat WHERE id = :showtimeSeatId;
-- still_valid가 거짓이면 ROLLBACK 후 409 HOLD_EXPIRED

-- ②
UPDATE seat_hold SET status = 'CONFIRMED'
WHERE id = :holdId AND status = 'HELD';
```

- ①의 `NOW(3)`은 문장이 시작된 시각이라, 만료 직전에 시작해 잠금을 기다린 요청이 만료 뒤에 잠금을 얻어도 통과할 수 있습니다. 예를 들어 다른 요청이 같은 행을 잠깐 잠갔다가 롤백한 경우입니다. ①-1은 새 문장이라 `NOW(3)`이 잠금을 얻은 뒤의 시각이고, 이 값으로 다시 판단합니다.
- ①이 이미 이 행의 배타 잠금을 쥐고 있어서 ①-1은 잠금을 더 기다리지 않습니다. 비관적 잠금(`SELECT ... FOR UPDATE`)을 따로 쓰지 않으므로 기준 구현은 그대로 조건부 UPDATE입니다.
- **Y1 기대 결과:** 만료 직전에 시작했지만 만료 뒤에 잠금을 얻은 확정·결제 접수 요청은 `409 HOLD_EXPIRED`입니다.

**결제 접수** (Mock PG 단계)

한 트랜잭션에서 좌석과 `seat_hold`를 `PAYMENT_PENDING`으로 바꾸고, `payment`를 `REQUESTED`로 저장한 뒤 커밋합니다. 좌석 UPDATE가 1행이면 직접 확정과 같은 방식으로 만료 시각을 한 번 더 확인합니다. Mock PG는 **커밋한 다음에** 호출합니다(I4, I5).

```sql
UPDATE showtime_seat
SET status = 'PAYMENT_PENDING', version = version + 1
WHERE current_hold_id = :holdId AND status = 'HELD'
  AND hold_expires_at > NOW(3);
-- 1행이면 직접 확정의 ①-1과 같은 재확인
```

**만료 정리 배치**

정리할 좌석을 잠금 없이 찾은 다음, 좌석마다 짧은 트랜잭션으로 정리합니다. 정리할 때 `current_hold_id`가 처음 찾았을 때와 같은지 다시 확인해서, 그사이 다른 요청이 인수하거나 확정한 좌석은 건드리지 않습니다.

```sql
-- 정리할 좌석 찾기 (잠금 없음)
SELECT id, current_hold_id FROM showtime_seat
WHERE status = 'HELD' AND hold_expires_at <= NOW(3)
LIMIT 500;

-- 좌석마다 BEGIN
UPDATE showtime_seat
SET status = 'AVAILABLE', current_hold_id = NULL,
    hold_expires_at = NULL, version = version + 1
WHERE id = :showtimeSeatId AND current_hold_id = :holdId
  AND status = 'HELD' AND hold_expires_at <= NOW(3);
-- 1행일 때만
UPDATE seat_hold SET status = 'EXPIRED', ended_at = NOW(3)
WHERE id = :holdId AND status = 'HELD';
-- COMMIT
```

- 확정(또는 결제 접수)과 만료 정리는 같은 `showtime_seat` 행의 잠금을 두고 차례를 기다립니다. 확정이 먼저 커밋되면 배치는 `CONFIRMED`를 읽어 0행이 되고, 배치가 먼저 커밋되면 확정은 `AVAILABLE`을 읽어 0행이 됩니다. 두 조건(`> NOW(3)`, `<= NOW(3)`)은 동시에 참일 수 없으므로 둘 다 성공하는 경우는 없습니다.
- 만료 정리 조건에는 `PAYMENT_PENDING`이 없습니다. 그래서 유효 시간 안에 결제가 접수된 좌석은 만료 시각이 지나도 그대로 유지됩니다.

### 3. 확정 재요청

| 단계 | 동작 |
| --- | --- |
| ⓪ | `holdId`로 `seat_hold`를 조회해 요청자가 소유자인지 확인합니다. 선점이 없거나 다른 사람의 선점이면 `404 HOLD_NOT_FOUND`입니다. |
| ① | `hold_id`로 `reservation`을 조회합니다(잠금 없음). 있으면 같은 `reservationId`로 `200`을 돌려줍니다. |
| ② | 없으면 시나리오 2의 확정 트랜잭션을 실행합니다. 성공하면 `201`입니다. |
| ③ | ②의 UPDATE가 0행이면 롤백한 뒤 `reservation`을 **새로 읽어서** 다시 조회합니다. 있으면 `200`입니다. |
| ④ | 그래도 없으면 선점 상태를 보고 `409 HOLD_EXPIRED` 또는 `HOLD_NOT_CONFIRMABLE`을 돌려줍니다. |

- 같은 확정 요청이 동시에 두 번 들어오면 ②에서 차례를 기다리고, 뒤의 요청은 0행이 됩니다. 이때 ③을 같은 트랜잭션 안에서 일반 SELECT로 하면, REPEATABLE READ 스냅샷 때문에 앞 요청이 만든 예약이 보이지 않을 수 있습니다. 롤백한 뒤 새로 조회하거나 `SELECT ... FOR SHARE`로 읽어야 합니다.
- `reservation.hold_id` UNIQUE는 위 흐름이 어긋나더라도 예약이 두 건 생기지 않게 막는 마지막 방어선입니다(I3). UNIQUE 위반이 나면 ③과 같이 처리합니다.

## 선점 반환

```sql
UPDATE showtime_seat
SET status = 'AVAILABLE', current_hold_id = NULL,
    hold_expires_at = NULL, version = version + 1
WHERE current_hold_id = :holdId AND status = 'HELD';
-- 1행일 때만
UPDATE seat_hold SET status = 'RELEASED', ended_at = NOW(3)
WHERE id = :holdId AND status = 'HELD';
```

0행이면 `seat_hold`를 확인합니다. 이미 `RELEASED`나 `EXPIRED`이거나 다른 요청에 인수된 본인 선점이면 `204`, `PAYMENT_PENDING`이나 `CONFIRMED`이면 `409 HOLD_NOT_RELEASABLE`을 돌려줍니다.

## 승인 처리 (Mock PG 단계)

결제, 예약, 좌석, 선점 이력을 한 트랜잭션에서 함께 바꿉니다. 통지와 재조회가 동시에 들어와도 `payment` UPDATE가 1행인 쪽만 다음 단계로 진행합니다.

```sql
UPDATE payment SET status = 'APPROVED', pg_transaction_id = :pgTxId
WHERE order_id = :orderId AND status IN ('REQUESTED', 'UNKNOWN');
-- 1행일 때만 아래 진행
INSERT INTO reservation (hold_id, holder_id, status, confirmed_at)
VALUES (:holdId, :holderId, 'CONFIRMED', NOW(3));
UPDATE showtime_seat SET status = 'CONFIRMED', version = version + 1
WHERE current_hold_id = :holdId AND status = 'PAYMENT_PENDING';
UPDATE seat_hold SET status = 'CONFIRMED'
WHERE id = :holdId AND status = 'PAYMENT_PENDING';
```

`CANCEL_REQUESTED` 상태에서 승인 통지가 오면 바로 확정하지 않고, PG의 최종 상태를 한 번 더 확인한 뒤 전이를 정합니다.

## 실험 기본 구현과의 차이

위 쿼리는 규칙을 지키는 버전입니다. 실험의 기본 구현은 문제를 재현하기 위해 일부 조건을 일부러 뺍니다. 테이블은 그대로 씁니다.

| 실험 | 기본 구현에서 빼는 것 |
| --- | --- |
| X1 | 조건부 UPDATE 대신 조회한 뒤 수정 |
| Y1 | 결제 시작 시 만료 시각 확인(`hold_expires_at > NOW(3)`)을 하지 않고, 만료 정리는 1분 주기 배치로만 처리 |
