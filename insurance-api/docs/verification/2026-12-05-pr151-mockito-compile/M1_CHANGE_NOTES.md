# M-1 보완 내용 (2026-12-05)

## 변경

WeatherObservationStorageTests의 claimEvents를 @MockitoBean에서 @TestBean(methodName="claimEventsFixture", enforceOverride=true)으로 교체했다. 정적 팩터리가 mock 생성 시 ClaimIntakeAnswer를 기본 Answer로 넣는다. 따라서 컨텍스트의 빈 교체 단계에서 고정 응답이 준비되며, 실제 접수 스케줄러가 시작된 뒤 pendingIds를 stubbing하거나 reset하지 않는다. @MockitoBean의 테스트별 자동 reset 대상에서도 이 빈을 분리했다.

ClaimIntakeAnswer는 pendingIds 호출에 빈 목록을 반환하고, 등록된 관찰 콜백이 있으면 호출한다. 다른 메서드는 Mockito RETURNS_DEFAULTS를 사용한다. Answer와 AtomicReference는 컨텍스트의 빈 수명을 따르며, 새 테스트 인스턴스마다 @BeforeEach에서 같은 참조를 얻어 콜백만 초기화한다. 실제 mock과 전용 Answer인지도 검사한다. 테스트 본문은 잠금 대기 여부와 CountDownLatch를 캡처한 콜백만 등록한다. 기존 finally와 추가 @AfterEach에서 콜백을 정리한다.

실제 ClaimIntakeScheduler와 별도 정규화 스케줄러는 유지한다. 잠금 대기 중 실제 접수 스케줄 호출, 제한 시간 내 종료, 실패 횟수·WEATHER_OBSERVATION_LOCK_TIMEOUT, 실패 시 미저장, 잠금 해제 후 재시도 성공의 기존 단언은 변경하지 않았다. 운영 코드와 M-2의 다른 테스트 클래스는 수정하지 않았다.

## 확인 범위

로컬 Spring Test 7.0.10 소스에서 TestBean의 정적 팩터리·enforceOverride 계약을 읽고 변경 구조를 정적으로 확인했다. git diff --check를 확인했다. 컴파일·테스트·DB·서버는 실행하지 않았다. COMPILE_REPORT.md의 이전 컴파일 성공은 M-1 보완 전 코드의 결과이므로 현재 수정본의 컴파일 성공으로 간주하지 않는다. 현재 수정본은 컴파일·정적 재확인이 필요하며, 런타임 오류 해결 여부도 실행 검증 전에는 확정하지 않는다.

지역 보완 창을 포함한 다른 worktree, 스테이징·커밋·푸시는 변경하지 않았다. 기존 검증 기록은 보존했다.
