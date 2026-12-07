# ADR 0003 백엔드 빌드 도구를 Gradle로 전환

- 날짜 2026-12-01
- 상태 제안
- 관련 범위 [ADR 0001 초기 기술 스택](0001-initial-stack.md), [백엔드 빌드 및 실행](../../backend/README.md)

## 맥락

백엔드는 초기 기술 스택에서 Maven Wrapper를 사용했습니다. 개발자가 익숙한 Gradle로 빌드, 테스트, 로컬 실행 절차를 옮깁니다.

## 검토한 대안

- Maven Wrapper를 유지합니다. 표준 빌드 단계의 실행 순서를 따라가기 쉽고 POM에 의존성과 플러그인 설정을 선언할 수 있습니다. 커스텀 작업은 플러그인 목표를 빌드 단계에 연결해야 하므로 설정이 길어질 수 있습니다. [Maven 빌드 수명 주기](https://maven.apache.org/guides/introduction/introduction-to-the-lifecycle.html)
- Gradle Wrapper로 전환합니다. 작업과 의존 관계를 직접 구성할 수 있고, 입력과 출력이 같으면 작업을 건너뛸 수 있습니다. 별도 설정으로 작업 결과를 빌드 캐시에서 재사용할 수 있습니다. 스크립트의 자유도가 높아 팀원이 작업 관계와 플러그인 설정을 이해해야 합니다. [Gradle 증분 빌드](https://docs.gradle.org/current/userguide/incremental_build.html) · [Gradle 빌드 캐시](https://docs.gradle.org/current/userguide/build_cache.html)

## 결정과 근거

Gradle Wrapper 9.9.3과 Groovy DSL을 사용합니다. Wrapper에 배포 SHA-256을 고정해 팀원이 같은 Gradle 버전을 사용하도록 합니다. Java 21은 도구 체인으로 지정하고, Spring Boot 4.2.0 플러그인과 BOM으로 기존 애플리케이션 및 테스트 의존성 구성을 옮깁니다. [Spring Boot 빌드 도구 지원](https://docs.spring.io/spring-boot/system-requirements.html)

## 결과와 재검토 조건

로컬 서버는 `bootRun`, 테스트는 `test`, 테스트와 패키징은 `build`로 실행합니다. CI를 추가할 때도 동일한 Wrapper의 `build`를 사용하고, Gradle이나 Spring Boot를 갱신할 때 팀 실행 환경과 플러그인 호환성을 확인합니다.

Windows에서 `gradlew.bat clean build`로 테스트 4개와 JAR 생성을 검증했습니다. 생성한 JAR에서 기본 프로필의 헬스 체크와 `local-showtime` 프로필의 회차 CRUD를 실행했습니다.
