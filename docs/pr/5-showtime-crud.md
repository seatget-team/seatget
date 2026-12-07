## 배경

도메인 설계가 확정되기 전에 회차 한 개 도메인으로 백엔드 CRUD 구조를 검증합니다. 재사용할 레이어의 책임을 정하고, 회차의 필드와 저장 방식은 설계가 확정될 때 교체할 수 있도록 합니다.

## 변경 내용

- `showtime` 아래에 컨트롤러, 서비스, 도메인 모델, 저장소를 두고 HTTP 요청·응답 DTO를 분리했습니다. [ADR 0002](../adr/0002-showtime-crud-layers.md)
- 회차 목록에 한국 시간 기준 `date`와 선택 `movieId` 필터를 적용했습니다. 응답에는 `items`, 문자열 ID, UTC ISO 8601 형식의 `startsAt`을 사용합니다. [API 명세 이슈 #3](https://github.com/seatget-team/seatget/issues/3)
- 회차 등록·상세 조회·전체 수정·삭제를 추가했습니다. CRUD는 `local-showtime` 프로필에서 활성화됩니다. 이 프로필은 기본적으로 `127.0.0.1`에 바인딩하며, 임시 데이터는 재시작하면 초기화됩니다.
- 백엔드 빌드·테스트·실행을 Gradle Wrapper 9.9.3으로 전환했습니다. [ADR 0003](../adr/0003-gradle-wrapper.md)

## 확인 방법

첫 번째 PowerShell에서 `backend` 디렉터리로 이동해 빌드와 테스트를 실행하고 서버를 시작합니다.

```powershell
.\gradlew.bat clean build
java -jar .\build\libs\seatget-api-0.0.1-SNAPSHOT.jar --spring.profiles.active=local-showtime
```

두 번째 PowerShell에서 회차를 등록한 뒤 같은 ID로 조회·수정·삭제합니다.

```powershell
$base = 'http://127.0.0.1:8080/api/v1/showtimes'
$list = $base + '?date=2026-12-01&movieId=movie_demo'
$body = @{
    movieId = 'movie_demo'
    movieTitle = 'Demo Movie'
    theaterName = 'Demo Theater'
    auditoriumName = 'Hall 1'
    startsAt = '2026-12-01T00:00:00+09:00'
}

$created = Invoke-WebRequest -Method Post -Uri $base -ContentType 'application/json' -Body ($body | ConvertTo-Json)
$created.StatusCode
$created.Headers['Location']
$item = $base + '/' + ($created.Content | ConvertFrom-Json).showtimeId

curl.exe -i $list
curl.exe -i $item

$body.auditoriumName = 'Hall 2'
Invoke-WebRequest -Method Put -Uri $item -ContentType 'application/json' -Body ($body | ConvertTo-Json)
curl.exe -i $item
curl.exe -i -X DELETE $item
curl.exe -i $item
curl.exe -i ($base + '?date=2026-02-30')
curl.exe -i $list
```

## 동작

- Gradle `clean build`에서 테스트 4개가 통과했습니다. 회차 CRUD, 한국 시간 자정 경계와 영화 ID 필터, 필수 입력과 날짜·시간 형식을 검증했습니다.
- 실제 HTTP 호출에서 등록 `201`과 `Location`, 목록·상세 조회와 수정 `200`, 삭제 `204`를 확인했습니다. 목록은 한국 시간 12월 1일 자정 회차를 포함했고, `startsAt`에 UTC 시각을 반환했습니다.
- 삭제한 회차를 다시 조회하면 `404 SHOWTIME_NOT_FOUND`가 반환되고 목록은 빈 배열을 반환했습니다. 존재하지 않는 날짜에는 `400 INVALID_REQUEST`가 반환됐습니다. 두 오류의 Content-Type은 `application/problem+json`이었습니다.
- 기본 프로필에서 헬스 체크가 `200`을 반환했고, 회차 목록 경로는 `404`를 반환했습니다.

아래 이미지는 2026년 12월 8일 Gradle로 빌드한 JAR를 실행해 캡처한 실제 HTTP 응답입니다.

![실행 중인 SeatGet 회차 CRUD API의 실제 HTTP 응답](assets/5-showtime-crud.png)

## 관련 Issue

Refs [#5](https://github.com/seatget-team/seatget/issues/5)
