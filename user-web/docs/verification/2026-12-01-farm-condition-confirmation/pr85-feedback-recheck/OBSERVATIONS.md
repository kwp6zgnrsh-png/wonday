# 관찰 사항: PR #85 피드백 재검증

작성일: 2026-12-02
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-condition-confirmation\wonday`, HEAD `6112a48` + 미커밋 수정

확정 결함은 없다. 아래는 결함이 아닌 관찰과 검증 한계다.

## O-1. 확인 완료 줄의 버전 중복 표기

- 패널은 `확인 완료 버전 {stored.confirmedTermsVersion} · 요청 버전 {stored.confirmedTermsVersion} 확인 결과`를 표시한다. 같은 값을 두 번 보여준다.
- 현재 요청은 바로 아래 줄의 `현재 요청 버전 {entry.request.termsVersion} · 상태`가 따로 보여준다.
- 계약("확인 완료 버전과 현재 요청 버전·상태를 각각 표시")은 충족한다.
- 다만 첫 줄의 '요청 버전'은 현재 요청이 아니라 성공 기록의 버전이다. 버전 2 성공 뒤 버전 3 요청 중에는 '요청 버전 2'와 '현재 요청 버전 3'이 함께 보여 혼동될 수 있다. 문구 정리를 권한다.

## O-2. 서버가 시작 시각을 판단할 수 없을 때도 beforeStart=false

- `beforeStart = startUnavailableReason(schedule, now) == null`이다(`WorkerJobPostingQueryService.java:110`).
- 시간대 없음(TIME_ZONE_UNAVAILABLE), 시작 시각 없음·모호(SCHEDULE_START_TIME_UNAVAILABLE)도 false가 된다.
- 프런트는 false를 받으면 '근무 시작 전까지만 재확인할 수 있어요'를 보인다. 실제 사유(시작 시각 확인 불가)와 문구가 다르다.
- 재확인을 막는 방향이라 안전하다. 다만 안내가 정확하지 않으므로, 필요하면 사유 필드나 별도 문구를 정할 수 있다.
- 이 경계를 다루는 기존 ServiceTest("3. 시작 시각과 시간대 경계")는 canApply·사유만 단언하고 beforeStart는 단언하지 않는다.

## O-3. 배포 순서

- 안내 문서대로, `beforeStart`가 없는 이전 서버 응답이면 조건 확인창이 항상 '서버의 근무 시작 상태를 확인할 수 없어요'로 막힌다.
- 다른 공고 화면은 파서가 누락을 허용해 유지된다.
- 서버를 먼저 배포해야 한다.

## O-4. 임시 사본에서 App 테스트 로드 실패(이전 O-5의 원인)

- 변이 확인용 임시 사본에는 저장소 루트의 `shared/`가 없다.
- 그래서 `src/ServerClaims.tsx`의 `../../shared/insuranceApi` import가 실패해 App 테스트 파일이 통째로 로드되지 않았다. 출력은 파일 단위 실패 1건이고 App 10개는 실행되지 않았다.
- 이번 1부 변이 실행의 tests 279는 이 때문이다(288 - 10 + 1).
- 사본 옆에 `shared/`를 복사한 뒤 App 파일만 다시 돌렸다.
- 상위 폴더 `OBSERVATIONS.md`의 O-5("무효 변이 M16의 원인 불명 fail 1")도 같은 원인으로 보인다.
  - 그때도 4개 파일 실행에서 fail 1이 나왔고, App을 뺀 hook·screen 재실행에서는 재현되지 않았다.
  - 따라서 그 변이 확인에서도 App 파일은 실행되지 않았을 가능성이 높다.
- 이전 기록은 수정하지 않고 여기에만 적는다.

## O-5. App 테스트의 PR #85 경로

- 작업 측 App 테스트는 PR #85 경로를 다루지 않아 변이 12종 중 App 수준에서 잡힌 것이 없었다. 해당 경로는 hook·screen·api·job-api가 모두 잡았다.
- App 수명 동안 이전 성공과 새 요청 실패의 분리를 확인하는 보완 테스트 1개를 추가했다. 이 테스트는 P1·P9·P10을 검출했다.

## O-6. 실행 환경

- Gradle 로그에는 Windows 출력의 CR이 들어 있다. 줄 끝 공백은 아니며 정리하지 않았다.
- Gradle이 `farm-api/build/` 아래 결과·리포트를 만든다. 무시 대상이며 git 상태에는 나타나지 않았다.
- Gradle 데몬 재사용 경고("2 busy … Daemons could not be reused")가 있었다. 다른 Gradle 프로세스가 돌고 있었던 것으로 보인다.
- 테스트의 Vite 서버는 연결된 node_modules의 `.vite` 캐시를 갱신한다.
