# 관찰 사항: WORK-01 날짜별 지원자 프런트 연결 검증

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\Desktop\wonday`, 브랜치 `codex/farm-applicants`, HEAD `c77124f` + 미커밋 WORK-01 프런트 변경

모두 결함이 아닌 사항이다. 운영 코드 결함은 이번 검증에서 찾지 못했다(`VERIFICATION_REPORT.md` 6절). 운영 코드는 수정하지 않았다.

| ID | 구분 | 요약 | 조치 |
|---|---|---|---|
| O-1 | 운영 코드(UX) | 창을 벗어나면 연락처 권한 거절 안내도 함께 사라짐 | 선택 |
| O-2 | 운영 코드(UX) | 전체 번호를 하이픈 없이 숫자만 표시 | 선택 |
| O-3 | 운영 코드 | 명단의 세션 차단 상태는 컴포넌트가 다시 만들어질 때만 풀림 | 참고 |
| O-4 | 운영 코드 | 상세를 새로 조회하는 동안 상세 전체가 '불러오는 중'으로 바뀜 | 참고 |
| O-5 | 계약 | 조건 응답의 `termsVersion`은 화면에서 쓰지 않음 | 참고 |
| O-6 | 운영 코드 | pagehide 뒤 persisted=false인 pageshow에서는 다시 조회하지 않음 | 참고 |
| O-7 | 검증 범위 | 실제 브라우저의 포커스·탭 전환은 단위 테스트로 확인 불가 | 직접 확인 필요 |
| T-1 | 테스트 도구 | 공용 `viteServer()` env 격리 보완 | 완료 |
| T-2 | 작업 상태 | `git status`의 "Filename too long" 경고 | 참고 |

## O-1. 창을 벗어나면 연락처 권한 거절 안내도 함께 사라짐

- **소스:** `FarmApplicants.tsx`의 `ApplicantContactView`. blur·visibilitychange(hidden)·pagehide 처리(`erase`)가 번호와 함께 `setError(null)`을 호출한다.
- **영향:** `CONTACT_ACCESS_DENIED` 안내("상세를 새로 조회해 주세요")를 받은 뒤 다른 창으로 잠깐 이동하면 안내가 사라진다. 그 상태에서 '전체 연락처 조회'를 다시 누르면 서버가 다시 403을 주므로 잘못된 번호가 나오지는 않는다. 안내만 한 번 더 받게 된다.
- **판단:** 개인정보 보호 쪽으로는 안전하다. 사용성 관찰로만 남긴다.

## O-2. 전체 번호를 숫자만으로 표시

- 연락처 응답의 `phone`(숫자 10~11자리)을 그대로 보여 준다(예: `01012345671`). 목록·상세의 마스킹 번호(`010-****-5671`)와 형식이 다르다.
- 설명 문서는 클릭 전화 링크를 만들지 않는다고만 정하고 표시 형식은 정하지 않았다. 표시용 하이픈 추가 여부는 화면 정책으로 정하면 된다. 이때 번호를 저장하거나 로그에 남기지 않는 조건은 유지해야 한다.

## O-3. 명단의 세션 차단 상태 해제 방식

- `FarmApplicants`의 `blocked` 상태(상세·연락처의 세션 오류)는 내부에서 다시 비우지 않는다. '로그인 상태 확인'이 `farmAuth.refresh()`를 부르면 App이 회원 정보를 잠시 비웠다가 다시 채운다. 이때 공고 상세가 다시 만들어지면서 풀린다.
- App 테스트에서 다른 고용주로 확인되면 이전 지원자·상세가 사라지는 것을 확인했다. 같은 고용주로 확인되는 경우도 같은 다시 만들기 경로를 거치는 것은 소스로만 확인했다.
- 컴포넌트를 단독으로 쓰면 차단이 풀리지 않는다. 다른 화면에 재사용할 때 이 점을 고려해야 한다.

## O-4. 상세를 새로 조회하는 동안 상세 전체가 바뀜

- '상세 새로 조회'나 `CONTACT_ACCESS_DENIED` 뒤 다시 조회하면, 응답이 올 때까지 상세 전체가 "지원자 상세를 불러오고 있어요."로 바뀐다. 연락처 영역도 이때 사라진다.
- 이전 상세나 번호를 새 응답 전에 보여 주지 않으므로 계약 위반이 아니다. 화면이 잠시 비는 현상만 참고로 적는다.

## O-5. 조건 응답의 `termsVersion` 미사용

- 서버 `MyApplicationResponses.Conditions`에는 `termsVersion`이 있다. 프런트 `conditions()`는 이 값을 복사하지 않고 화면에도 쓰지 않는다.
- 조건 버전은 지원 항목의 `appliedTermsVersion`·`latestTermsVersion`으로 표시하므로 지금 화면에는 지장이 없다.

## O-6. pagehide 뒤 persisted=false인 pageshow

- `useApplicantResource`는 pagehide에서 숨김 표시를 켜고, `pageshow.persisted === true`일 때만 다시 조회한다.
- 실제 브라우저에서 bfcache에 들어가지 않은 페이지는 새로 불러오므로 문제가 되지 않는다. jsdom에서는 persisted=true인 경우만 확인했다.

## O-7. 단위 테스트로 확인할 수 없는 범위

다음은 사용자 직접 확인이나 통합 검증이 필요하다.

- 실제 브라우저의 창 포커스·탭 전환·bfcache. 이번에는 `document.hasFocus`·`visibilityState`를 모의하고 이벤트를 직접 보냈다.
- 실제 서버의 소유자·현재 회차·역할 검사, 커서 생성·만료(INVALID_CURSOR), 연락처 권한 재확인(403)
- 프록시(`/api/farm` → `/api`)와 Security 체인의 401/403

## T-1. 공용 `viteServer()` env 격리(검증자 보완 완료)

`user-web/tests/farm-login-support.mjs`의 `viteServer()`에 다음을 적용했다.

- `envDir: false`로 `.env*` 파일을 읽지 않는다.
- 테스트 프로세스의 `VITE_*` 값을 지운다.
- 테스트가 넘긴 가상 값만 쓴다.

이 폴더에는 env 파일과 env 사용 코드가 없지만, 요청한 격리 조건에 맞추고 이후 기능이 env를 쓸 때를 대비한 것이다. 공고 등록 worktree에도 같은 보완을 별도로 했다. 두 브랜치를 합칠 때 같은 내용이 겹친다.

## T-2. `git status`의 "Filename too long" 경고

기존 미추적 기록 `farm-api/docs/verification/2026-11-25-job-06-schedule-update/test-results-html/…` 아래 경로가 Windows 경로 길이 제한을 넘어 경고가 난다. 이번 작업과 무관하며, 기록을 보존하려고 그대로 두었다.
