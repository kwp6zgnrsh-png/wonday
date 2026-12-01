# 관찰 사항: 공고 등록 API·카카오 지도 위치 선택 검증

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-job-create\wonday`, 브랜치 `codex/farm-job-create`, HEAD `c77124f` + 미커밋 구현
관련 문서: `VERIFICATION_REPORT.md`(7절 요약), `FIX_REQUEST.md`(결함 F01·F02)

이 문서는 결함으로 분류하지 않은 사항만 모은다. 운영 코드 결함은 `FIX_REQUEST.md`에 따로 있다. 운영 코드는 수정하지 않았다.

| ID | 구분 | 요약 | 조치 필요 |
|---|---|---|---|
| E-1 | 로컬 환경 | 백엔드 정적 검사 2개 실패는 CRLF 줄바꿈 때문이며 이번 변경과 무관 | 선택(테스트 측 보완 검토) |
| E-2 | 작업 상태 | 설명에 없던 CI 파일 수정, 남은 AUTO_MERGE 파일, `.env.local` 존재 | 확인 |
| O-1 | 운영 코드 | 위치 선택 화면을 닫아도 주소 검색 15초 타이머가 남음 | 낮음 |
| O-2 | 운영 코드 | SecurityConfig 추가 줄만 공백 들여쓰기 | 정리 선택 |
| O-3 | 테스트 도구 | 공용 `viteServer()`가 원래 `.env.local`을 자동으로 읽던 구조 | 보완 완료, 유지 필요 |
| O-4 | 검증 범위 | 경로 우선순위·프록시·Security 401/403은 단위 테스트로 확인 불가 | 통합 검증 시 확인 |
| O-5 | 계약 | 일급 상한이 프런트(2^53−1)와 서버(Long)에서 다름 | 참고 |
| O-6 | 운영 코드 | 브라우저 기본 검증(required)과 앱 검증이 이중으로 동작 | 참고 |
| O-7 | 운영 코드 | 결과 미확정 상태는 화면 메모리에만 있어 새로고침하면 사라짐 | 참고 |

## E-1. 백엔드 실패 2건은 로컬 줄바꿈 환경 문제

- **현상:** 다음 두 테스트가 이 PC에서 실패한다.
  - `WorkApplicantsDemoPageTest`(56행, "SecurityConfig 선언…" 1개)
  - `MyApplicationsDemoPageTest`(62행, "SecurityConfig 선언…" 1개)
- **원인:**
  - 이 PC의 git 설정은 `core.autocrlf=true`다. `git ls-files --eol` 결과 `SecurityConfig.java`는 index가 LF, 작업 폴더가 CRLF다. 이번에 바뀌지 않은 `Member.java`도 작업 폴더는 CRLF다.
  - 두 테스트는 `"\n\t\t\t\t\t\t"`가 들어간 여러 줄 문자열을 `contains`로 찾는다.
- **확인한 근거(node로 문자열 비교):**
  - CRLF 원본에서는 두 문자열이 모두 없다.
  - CR을 지운 LF 버전과 `git show HEAD:` 원본(LF)에서는 모두 있다.
  - HEAD 대비 SecurityConfig의 실제 차이는 `GET /api/job-postings/options` EMPLOYER 규칙 한 줄 추가뿐이다.
- **판단:** 공고 등록 변경과 무관하다. 운영 결함이 아니다. 다른 기능의 테스트라서 수정하지 않았고, 이 실패를 통과로 기록하지 않는다. LF 체크아웃(예: GitHub CI)에서 통과하는지는 확인하지 않았다.
- **제안:** 해당 테스트들이 원본을 읽은 뒤 `\r\n`을 `\n`으로 정규화하면 Windows 로컬에서도 같은 결과를 낼 수 있다. 수정 여부는 해당 기능 담당이 정한다.

## E-2. 작업 상태에서 확인한 점(Git 상태는 바꾸지 않음)

- **CI 파일 수정:** 요청 설명에 없던 `.github/workflows/ci-cd.yml` 수정이 있다. 프런트 빌드 단계에 `VITE_KAKAO_MAP_JAVASCRIPT_KEY: ${{ vars.VITE_KAKAO_MAP_JAVASCRIPT_KEY }}` 3줄을 추가했다. 설명 문서(`farm-job-create-api.md`)에는 적혀 있다. 커밋 범위에 포함할지 확인이 필요하다.
- **AUTO_MERGE 파일:** git 디렉터리(`Desktop\wonday\.git\worktrees\wonday`)에 이전 병합에서 남은 `AUTO_MERGE` 파일이 있다. MERGE_HEAD가 없으므로 병합 대기 상태는 아니다.
- **`.env.local`:** `user-web/.env.local`이 존재한다. 이름만 확인했고 내용은 열지 않았다. `.env.example`도 읽지 않았다.

## O-1. 위치 선택 화면을 닫아도 주소 검색 타이머가 남음

- **현상:** 주소 검색 응답을 기다리는 중에 `FarmWorkplacePicker`가 언마운트돼도 15초 시간 제한 타이머는 해제되지 않는다.
- **확인:** 임시 탐색 테스트로 확인했다. 언마운트 직후 가짜 타이머 목록이 `[15000]`이다. 시간이 지나 실행돼도 순번 검사 때문에 화면 상태를 바꾸지 않았고 React 경고도 없었다.
- **원인(소스):** `search()`의 `timer`는 `finally`에서만 정리된다. effect 정리 함수는 순번(`sequence`)만 올린다.
- **영향:** 사용자에게 보이는 영향은 없다. 화면 이동이 잦으면 짧은 시간 동안 불필요한 타이머가 남는다.
- **제안:** 진행 중인 검색 타이머를 ref로 보관하고 정리 함수에서 해제한다. 결함 F02(검색 중 표시가 남음)를 고칠 때 함께 다루기 좋다.

## O-2. SecurityConfig 추가 줄의 들여쓰기

- 새 규칙 `.requestMatchers(HttpMethod.GET, "/api/job-postings/options").hasRole("EMPLOYER")`는 공백 들여쓰기다. 바로 위 `mine` 규칙 등 주변 줄은 탭이다. 아래쪽 기존 몇 줄도 공백이라 이미 섞여 있었다.
- 동작과는 무관하다. 다만 SecurityConfig 원문 문자열을 찾는 정적 테스트가 많으므로, 들여쓰기에 기대는 여러 줄 검사를 추가할 때는 주의해야 한다.

## O-3. 공용 `viteServer()`의 env 파일 자동 로드(보완 완료)

- **이전:** `user-web/tests/farm-login-support.mjs`의 `viteServer()`는 Vite 기본값대로 `user-web/.env`·`.env.local`을 읽었다. 이번 기능부터 `farmKakaoMap.ts`가 `import.meta.env.VITE_KAKAO_MAP_JAVASCRIPT_KEY`를 쓴다. 그래서 App을 렌더링하는 모든 테스트가 실제 키를 테스트 모듈에 불러올 수 있었다.
- **보완(검증자):** `envDir: false`로 바꾸고 테스트 프로세스의 `VITE_*` 값을 지운다. 테스트가 넘긴 가짜 값(`viteServer({ VITE_KAKAO_MAP_JAVASCRIPT_KEY: FAKE_KEY })`)만 쓴다.
- **유의:** 앞으로 env 값을 쓰는 소스를 추가하면 테스트에서도 가짜 값을 직접 넘겨야 한다. 이 보완을 되돌리면 실제 키가 다시 테스트에 들어올 수 있다.
- `user-web/tests` 밖에서 `createServer`를 직접 쓰는 기존 테스트 중 App을 불러오는 것은 없다(검색 확인).

## O-4. 단위 테스트로 확인할 수 없는 범위

다음은 통합 검증이나 사용자 수동 확인이 필요하다.

- `GET /api/job-postings/options`와 기존 `GET /api/job-postings/{id}` 매핑 중 어느 쪽이 선택되는지
- 프록시 경로 변환(`/api/farm` → `/api`)
- Spring Security 체인의 실제 401/403과 규칙 순서. 이번에는 소스 문자열의 선언 순서만 확인했다.
- 실제 POST 저장 결과: description의 항목별 결합, 좌표·작업군·날짜 저장
- 실제 카카오 SDK 로딩, 도메인 등록, 주소 검색 결과의 x·y 형식, 지도 클릭·끌기·크기 변경
- 실제 브라우저의 bfcache(pagehide·pageshow) 동작

## O-5. 일급 상한의 프런트·서버 차이

- 일급: 프런트 모델은 `Number.MAX_SAFE_INTEGER`(9007199254740991)까지 받는다. 서버 DTO는 `Long dailyWage`(`@Positive`, Strict 역직렬화)다. 프런트에서 넘어가는 값은 서버 Long 범위 안이므로 지금은 문제가 없다.
- 정원: 양쪽 모두 2147483647(`Integer headcount`)로 같다.
- 실제 업무상 일급 상한을 둘지는 정책 문제다. 이번 범위에서 판단하지 않았다.

## O-6. 브라우저 기본 검증과 앱 검증의 이중 동작

- 제목·품목·작업형태·작업군·시·군·상세 작업지 등은 `required`다. 그래서 실제 브라우저에서는 빈 칸이 있으면 브라우저 기본 안내가 먼저 뜨고 submit 이벤트가 일어나지 않는다. 앱의 안내 문구는 보이지 않는다.
- 위치 확정·근무일·좌표는 hidden 입력이라 브라우저 기본 검증이 없고, 앱 검증(`postingDraft`)이 막는다.
- 테스트는 두 경로를 모두 확인했다.
  - `requestSubmit()` 경로: 위치 미확정 안내
  - submit 이벤트 직접 발생 경로: 작업군 미선택·근무일 없음 안내와 `checkValidity() === false`
- 기능상 문제는 아니다. 안내 문구가 두 방식으로 나뉜다는 점만 참고로 적는다.

## O-7. 결과 미확정 상태는 화면 메모리에만 있음

- 결과 미확정(POST 5xx·통신 오류 등) 표시는 React 상태에만 있다. 새로고침하거나 App을 다시 열면 사라진다.
- 설명 문서는 "입력·응답을 브라우저 저장소나 로그에 저장하지 않는다"고 정하고 있어 설계와는 일치한다. 미확정 표시가 사라진 뒤 다시 등록하면 중복 공고가 생길 수 있다.
- 같은 세션 안에서 로그인 재확인만으로 미확정이 풀리는 경우는 결함 F01로 따로 보고했다. 새로고침 뒤의 동작은 설계 범위로 보고 결함으로 분류하지 않았다.
- 서버에 요청 식별 키(멱등 키)가 없다는 점은 문서에도 명시돼 있다. 중복 방지를 강화하려면 서버 계약 변경이 필요하다.
