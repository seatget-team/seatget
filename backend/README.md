# 백엔드

좌석 조회, 선점과 만료, 예약 확정에 필요한 API와 도메인 코드를 관리합니다. 기능 구현과 함께 동일 좌석에 여러 요청이 들어와도 예매 상태가 일관적인지 검증합니다.

Java 21을 준비하고 `backend` 디렉터리에서 Gradle Wrapper를 실행하세요. 처음 실행할 때 Wrapper가 지정된 Gradle 버전을 내려받습니다.

| 작업 | Windows PowerShell | macOS/Linux |
| --- | --- | --- |
| 서버 실행 | `.\gradlew.bat bootRun` | `./gradlew bootRun` |
| 기본 테스트 | `.\gradlew.bat test` | `./gradlew test` |
| 기본 테스트 및 빌드 | `.\gradlew.bat build` | `./gradlew build` |
| MySQL 통합 테스트 | `.\gradlew.bat mysqlTest` | `./gradlew mysqlTest` |

서버 기동 후 [상태 확인 API](http://localhost:8080/actuator/health)에서 `UP`을 확인할 수 있습니다. 실행 가능한 JAR는 `build/libs/seatget-api-0.0.1-SNAPSHOT.jar`에 생성됩니다.

## 실행 프로필

| 프로필 | 제공하는 기능 |
| --- | --- |
| 기본 | DB 없이 기동 및 상태 확인 |
| `local-showtime` | [PR #8](https://github.com/seatget-team/seatget/pull/8)의 메모리 회차 CRUD. `bootRun --args=--spring.profiles.active=local-showtime`으로 실행 |
| `local-mysql` | MySQL 물리 좌석 CRUD와 회차별 좌석 조회. 첫 실행 시 Flyway가 테이블을 생성 |

두 로컬 프로필은 서로 다른 회차 ID를 사용합니다. 함께 지정하면 MySQL 좌석 API만 노출합니다. MySQL 회차 CRUD와 선점·확정은 후속 작업입니다. [ADR 0004](../docs/adr/0004-mysql-seat-api.md)

## 좌석 API 검증

Docker 엔진을 시작한 뒤 `backend`에서 아래 명령을 실행하세요. `mysqlTest`는 Testcontainers로 일회용 MySQL 8.4를 시작합니다. Compose나 별도 계정 설정 없이 빈 DB 마이그레이션부터 검증할 수 있습니다. 기본 `build`는 Docker가 없어도 동작합니다.

```powershell
.\gradlew.bat build mysqlTest --rerun-tasks
```

## 로컬에서 직접 호출하기

1. [인프라 안내](../infra/README.md)에 따라 빈 개발용 `seatget` DB로 MySQL 8.4를 시작합니다. 백엔드에도 같은 `MYSQL_PASSWORD` 환경 변수를 설정합니다. 기본 포트 `3306`을 바꿨다면 `MYSQL_PORT`도 전달합니다.
2. `backend`에서 `.\gradlew.bat bootRun --args=--spring.profiles.active=local-mysql`을 실행합니다. 서버와 DB는 로컬 주소 `127.0.0.1`을 사용합니다.
3. 테이블이 생성되면 빈 개발용 DB에서 [예시 SQL](src/test/resources/seat-demo.sql)을 한 번 실행합니다. 상영관 `2`의 좌석 `11`~`13`을 회차 `101`과 `102`에 각각 배치합니다. 예시 데이터는 자동으로 들어가지 않습니다.
4. 다른 PowerShell에서 호출합니다. 새로 등록한 좌석은 기존 두 회차에 추가되지 않습니다.

```powershell
$base = 'http://127.0.0.1:8080/api/v1'
$seats = "$base/auditoriums/2/seats"
Invoke-RestMethod "$base/showtimes/101/seats"
Invoke-RestMethod "$base/showtimes/102/seats"
$seat = Invoke-RestMethod -Method Post -Uri $seats -ContentType 'application/json' -Body '{"row":"B","number":4}'
$item = "$seats/$($seat.seatId)"
Invoke-RestMethod $item
Invoke-RestMethod -Method Put -Uri $item -ContentType 'application/json' -Body '{"row":"B","number":5}'
Invoke-RestMethod -Method Delete -Uri $item
```

중복 위치 등록·수정은 `409 SEAT_POSITION_CONFLICT`, 회차에 배치된 좌석 수정·삭제는 `409 SEAT_IN_USE`입니다. 잘못된 입력은 `400 INVALID_REQUEST`, 존재하지 않는 상영관·좌석·회차는 각각 `404 AUDITORIUM_NOT_FOUND`, `404 SEAT_NOT_FOUND`, `404 SHOWTIME_NOT_FOUND`입니다.

상영관·좌석·회차 경로 ID는 선행 0이 없는 10진 양의 정수만 받습니다. 예를 들어 `DELETE /api/v1/auditoriums/2/seats/011`은 `400 INVALID_REQUEST`를 반환하고 11번 좌석을 삭제하지 않습니다.

행 이름은 앞뒤 공백을 제거한 뒤 유니코드 코드 포인트 기준 1~10자입니다. 좌석 API의 성공·오류 응답에는 `Cache-Control: no-store`를 적용합니다. `500 INCONSISTENT_SEAT_DATA`가 발생하면 [ADR 0004](../docs/adr/0004-mysql-seat-api.md)에 따라 서버 로그에 표시된 회차별 좌석의 상영관, 상태, 만료 시각을 확인하세요.
