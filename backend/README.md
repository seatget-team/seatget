# 백엔드

좌석 조회, 선점과 만료, 예약 확정에 필요한 API와 도메인 코드를 관리합니다. 기능 구현과 함께 동일 좌석에 여러 요청이 들어와도 예매 상태가 일관적인지 검증합니다.

Java 21을 준비하고 `backend` 디렉터리에서 Gradle Wrapper를 실행하세요. 처음 실행할 때 Wrapper가 지정된 Gradle 버전을 내려받습니다.

| 작업 | Windows PowerShell | macOS/Linux |
| --- | --- | --- |
| 서버 실행 | `.\gradlew.bat bootRun` | `./gradlew bootRun` |
| 테스트 | `.\gradlew.bat test` | `./gradlew test` |
| 테스트 및 빌드 | `.\gradlew.bat build` | `./gradlew build` |

서버 기동 후 [상태 확인 API](http://localhost:8080/actuator/health)에서 `UP`을 확인할 수 있습니다. 실행 가능한 JAR는 `build/libs/seatget-api-0.0.1-SNAPSHOT.jar`에 생성됩니다.

로컬에서 회차 CRUD를 실행하려면 `bootRun`에 `--args=--spring.profiles.active=local-showtime`을 붙이세요.
