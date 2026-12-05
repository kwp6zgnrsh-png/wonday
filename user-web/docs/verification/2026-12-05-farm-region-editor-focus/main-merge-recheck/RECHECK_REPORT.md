# 검색 지역 보완 창: 최신 main 통합 후 훅·화면 테스트 재검증 (2026-12-05)

## 결론

- 병합 커밋 대기 상태에서 지정한 2개 파일을 각각 전체 실행했다.

  | 파일 | 결과 |
  |---|---|
  | `farm-job-server-search-hook.test.mjs` | **98/98 통과** |
  | `farm-job-server-search-screen.test.mjs` | **140/140 통과** |

  - 실패·취소·건너뜀은 0이고, 두 파일 모두 종료 코드 0이다.
- 이번 개수는 직접 집계했다. 병합 전 기록(npm-ci-recheck: 98·140)과 합산하지 않는다.
  - 화면 파일의 개수는 같지만 구성이 다르다. main이 검색 UI 테스트 4건을 교체했다(아래 "테스트 구성 변화").
- **결함**: 없음.
- 병합 상태, 인덱스, 스테이징 목록, 대상 파일은 실행 전후로 같다.
- 이 결과는 jsdom과 모의 fetch를 쓴 훅·화면 단위 테스트다. 실제 브라우저·서버·DB 검증은 하지 않았다.

## 작업 대상과 병합 상태 (실행 전 확인)

| 항목 | 값 | 요청서와 일치 |
|---|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-region-editor-focus\wonday` | 예 |
| 브랜치 | `codex/farm-region-editor-focus` | 예 |
| HEAD | `7f03bbfc70e513654fcf44ad72cf404e76ac56d3` | 예 |
| MERGE_HEAD | `f7ff747a818a6d6269dad1d4d42ef15fb811e0bd` (= `origin/main`) | 예 |
| MERGE_MODE | `no-ff` | - |
| 병합 기준점 | `009a3ee92c41bc44f5160f3d14a71af2ae81f110` | - |
| 스테이징 | 180개 | 예 |
| 미스테이징 | 0 | 예 |
| 미해결 충돌 | 0 | 예 |

### 대상 파일의 병합 결과

| 파일 | 병합 결과 |
|---|---|
| `useFarmPostingRegion.ts` | HEAD 판 그대로 (main은 기준점에서 바꾸지 않음) |
| `FarmPostingRegionPanel.tsx` | HEAD 판 그대로 (main은 바꾸지 않음) |
| `farm-job-server-search-hook.test.mjs` | HEAD 판 그대로 (main은 바꾸지 않음) |
| `farm-job-server-search-screen.test.mjs` | 양쪽 변경이 자동 병합됨 |
| `docs/farm-region-editor-focus.md` | HEAD 판 그대로 (main에는 없는 파일) |

화면 테스트의 자동 병합은 다음과 같이 확인했다.

- 병합본과 main 판의 차이가 브랜치 변경(기준점 → HEAD)과 줄 단위로 정확히 같다.
- 병합본과 HEAD 판의 차이가 main 변경(기준점 → main)과 줄 단위로 정확히 같다.
- 따라서 양쪽 변경이 겹치지 않았고, 빠지거나 중복된 줄 없이 합쳐졌다.

main 변경(+66/−20) 내용은 다음과 같다.

- 검색어 입력칸을 직접 입력하는 대신 `show({ q })`로 넣는다.
- 검색 선택지 재조회 관련 `[P2-2 보강]` 테스트를 교체했다.

### 의존성

- `user-web/node_modules`는 이 worktree의 일반 폴더다. junction·심볼릭 링크가 아니다(PowerShell `LinkType` 비어 있음).
- main의 `package.json` 변경은 스크립트 1줄 추가(`test:banking-production`)뿐이다.
  - 의존성 목록은 바뀌지 않았다.
  - `package-lock.json`의 sha256(`0267a960…`)도 설치 시점과 같다.
- vite, react, react-dom, jsdom의 설치 버전이 잠금 파일과 일치한다.
- 이번에는 설치·갱신을 하지 않았다.

## 실행

```
cd user-web
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-region-editor-focus/wonday/user-web/docs/verification/2026-12-05-farm-region-editor-focus/main-merge-recheck/.vite-cache-tmp \
FARM_TEST_VITE_CONFIG_LOADER=runner \
node --test tests/<파일>
```

- 두 환경 변수의 지원 여부는 `tests/farm-login-support.mjs`의 `viteServer()`에서 확인했다.
- 실행 방식
  - 파일마다 별도 프로세스로 실행했고, 이름 필터는 쓰지 않았다.
  - 환경 변수는 실행 프로세스에만 지정했다.
- 캐시 처리
  - 임시 캐시는 실행 뒤 삭제했다.
  - `node_modules/.vite`·`.vite-temp`는 생기지 않았다.

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | todo | 종료 코드 | 시간 |
|---|---|---|---|---|---|---|---|---|
| farm-job-server-search-hook.test.mjs | 98 | 98 | 0 | 0 | 0 | 0 | 0 | 약 2.1초 |
| farm-job-server-search-screen.test.mjs | 140 | 140 | 0 | 0 | 0 | 0 | 0 | 약 6.1초 |

공통 `afterEach` 검사가 모든 테스트 뒤에 통과했다.

- 화면 파일
  - 예상 밖 요청 없음
  - 콘솔 오류 없음
  - 언마운트 뒤 모달 소유권 없음
  - `[inert]` 0개
- 훅 파일
  - 남은 타이머 없음
  - 예상 밖 요청 없음

### 테스트 구성 변화 (병합 전 실행 기록과 이름 비교)

- **훅**: 병합 전과 98개의 이름이 모두 같다.
- **화면**: 136개는 같고, main 쪽 변경으로 4건이 교체됐다.

  | 병합 전 (사라짐) | 병합 후 (새로 생김) |
  |---|---|
  | [P2-2 보강] 다시 조회 중에도 검색 가능, 다시 실패해도 초안 유지 | [P2-2 보강] 다시 조회 중에도 검색 가능, 다시 실패해도 UI 초안과 재적용 값 유지 |
  | [P2-2 보강] 선택지에서 고용주 확인 → 버튼·Enter·초기화 모두 검색 차단, 초안 유지 | [P2-2 보강] 재조회에서 고용주 확인 → 적용 차단과 기존 필터 표시 보존 |
  | [P2-2 보강] 선택지에서 다른 회원 확인 → … | [P2-2 보강] 재조회에서 다른 회원 확인 → … |
  | [P2-2 보강] 선택지에서 로그아웃 확인 → … | [P2-2 보강] 재조회에서 로그아웃 확인 → … |

  - 교체 내용은 main 판과 바이트 단위로 같다. 이 브랜치가 바꾼 것이 아니다.
  - 새 테스트도 계정 변경 시 다음을 단언한다.
    - 적용 버튼 비활성
    - 버튼·폼 제출·초기화로 적용 콜백이 호출되지 않음
    - 초안 표시 유지
    - fieldset 비활성
  - 지역 보완 회귀 테스트(창 전환·탭 숨김·저장 중 blur·복귀 500·계정 변경 3건·미확정 창 전환)는 모두 남아 있고 통과했다.

## 중점 검증별 결과 (실행한 테스트 기준)

### 1. 초안 보존

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| blur 후 시·도·시·군·구 선택·초안 보관, 같은 고용주 확인 뒤 복원 | 화면 "창 전환은 지역 선택을 보관하고 같은 고용주 확인 후 편집기로 복원, 확인 체크는 초기화" | 통과 |
| 확인 체크 해제, 재동의 전 저장 불가 | 같은 테스트(`box().checked===false`, "저장 내용 확인" disabled) | 통과 |
| 복귀만으로 지역 GET·PUT 없음 | 같은 테스트(PUT 0, 지역 GET 1 유지), "미확정 저장의 창 전환은 초안을 유지하고 복귀가 자동 PUT을 보내지 않음" | 통과 |
| 탭 숨김·복귀 확인 500 뒤 복원 | "탭 숨김에도 지역 선택은 보관하고 visible 복귀 확인 뒤 복원", "복귀 확인 500은 초안을 가린 채 보관하고 재확인 성공 뒤 복원" | 통과 |

### 2. 개인정보·계정 변경 보호

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| 이탈·인증 대기·실패 중 주소·지역·결과 숨김 | 화면 "창 전환은…", "복귀 확인 500…", 훅 "blur는 전송 중 PUT과 최초 본문을 유지하고 확인 완료 전 자료를 숨김" | 통과 |
| 늦은 세션 응답·배경 인증 복원이 숨김을 해제하지 않음 | 훅 "blur는 전송 중 PUT…"(`restoreVerifiedSession` 뒤 `ready=false`), "blur 뒤 늦은 세션 확인은 자료를 다시 표시하지 않고 다음 focus에서 확인" | 통과 |
| 다른 고용주·같은 ID 근로자·로그아웃에서 이전 창 미복원 | 화면 "편집 중 창 전환 후 …확인은 이전 창·주소·지역을 복원하지 않음" 3건, 기존 "저장 중 …" 3건·"[D-4 보강] 조회 중 변경 뒤 …" 3건 | 통과 |

### 3. 요청·이력 보존

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| 일반 blur 중 승인된 PUT과 최초 본문 유지 | 훅 "blur는 전송 중 PUT…", 화면 "저장 중 blur는 PUT을 유지하고 완료 뒤 같은 회원 복귀에서 성공을 복구" | 통과 |
| 배경 성공은 같은 회원 확인 전 숨김 | 위 두 테스트 | 통과 |
| 초안·이전 성공·미확정 이력 보존, 재확인은 사용자 조작으로만 같은 본문 | 훅 "blur는 지역 GET만 취소하고 늦은 응답은 원래 초안을 덮지 않음", 화면 "미확정 저장의 창 전환…", "[D-4 보강] 미확정 비교 중에는 … 재확인 본문 유지" | 통과 |
| pagehide·탭 숨김·언마운트 중단 정책 | 훅 "pagehide → 중단·숨김, 복귀 뒤 미확정", "탭 숨김 → 중단, 해제 → 중단", "훅 해제 → 전송 중 PUT 중단", "[D-1 보강] 재확인 … 대기 중 페이지 이탈 …" 2건, 화면 "pagehide → 창 닫힘·PUT 중단…" | 통과 |
| 취소된 GET의 늦은 응답이 초안을 덮거나 창을 열지 않음 | 훅 "blur는 지역 GET만 취소하고…", 화면 "[D-2 보강] 409/미확정: 비교 준비 중 blur/pagehide → …" 4건 | 통과 |

### 4. 모달·main 통합

| 확인 항목 | 근거 | 결과 |
|---|---|---|
| 숨김 중 포커스 트랩·inert 해제 | 화면 "창 전환은…"(blur 뒤 `[inert]` 0개, 소유권 유지) | 통과 |
| 복원 시 모달 중복 없음 | 복원 테스트들의 `dialogs()===1` | 통과 |
| 실제 닫기·계정 차단·언마운트 뒤 소유권 정리 | 계정 변경 3건의 소유권 없음, 공통 `afterEach`의 언마운트 뒤 소유권·inert 검사 | 통과 |
| main 검색 UI 기대값과 지역 보완 회귀 검증의 공존 | 위 "테스트 구성 변화". main 교체분 4건과 지역 보완 회귀 테스트 모두 통과 | 통과 |
| 기존 예상 밖 요청·콘솔 오류·정보 보호 검사 유지 | 공통 `afterEach`는 병합으로 바뀌지 않았다(main 변경 diff에 없음) | 유지 |

## 결함·관찰 사항

- **결함:** 없음.
- 관찰:
  - **H-1. main 쪽에서 `[P2-2 보강]` 4건의 이름과 시나리오가 바뀌었다.**
    - Enter 제출이 폼 제출(`submitForm`)로 바뀌었고, 검색어 대신 작업군·날짜 초안을 쓴다.
    - main의 검색어 입력 UI 변경에 따른 것이다. 지역 보완 수정과는 무관하다.
    - 검증 목적(계정 변경 시 적용 차단·초안 보존)은 유지된다.
  - **H-2. 이전 기록의 F-1·F-2 공백(일반 blur 중 재확인 GET, 저장 중 탭 숨김의 화면 동작)은 그대로다.** 병합으로 새 테스트가 추가되지 않았다.
  - **H-3. F-4(실제 브라우저의 Alt+Tab·캡처 도구 이벤트 순서)는 여전히 실제 브라우저 검증이 필요하다.**
  - **H-4. `user-web/.gitignore`의 `logs` 규칙 때문에 이 기록의 `logs/`는 Git에서 무시된다.** 기록을 커밋하려면 강제로 추가해야 한다.

## 미검증 범위

- 지정한 2개 외 테스트 전체. main이 바꾼 다음 파일들은 실행하지 않았다.
  - `farm-job-server-search-app`, `farm-job-screens`, `farm-home-tabs-screen`, `farm-favorites-*`, `farm-region-map-ux`
  - 브라우저 spec
- 타입 검사, 빌드, lint
- 실제 브라우저, 서버, DB, 통합 테스트
- 병합 커밋 생성 이후 상태(이번 검증은 커밋 전 인덱스 기준)

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256(`13c9356b…`)·스테이징 수 (`git.txt`) | 같음 |
| MERGE_HEAD, MERGE_MSG sha256, MERGE_MODE, 스테이징 diff sha256(`16d14044…`), 미스테이징·미해결 수 (`merge.txt`) | 같음 |
| 스테이징 목록 180줄 (`staged-name-status.txt`) | 같음 |
| `git status --porcelain -uall` (이 폴더 제외, 180줄) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,343개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일) |
| 대상 5개 파일, `package.json`, `package-lock.json`, 이전 보고서 2개의 sha256 (`target-hashes.txt`) | 같음 |
| `git diff --cached --check` | 종료 코드 0 |

- Git 명령은 `GIT_OPTIONAL_LOCKS=0`으로 실행해 인덱스를 갱신하지 않았다.
- 스테이징·스테이징 해제·병합 완료·병합 취소·브랜치 전환·reset·clean·stash·커밋·푸시는 하지 않았다.
- 다른 worktree는 건드리지 않았다.
- 의존성은 설치·갱신하지 않았다.
- 제품 코드·테스트·기존 검증 기록은 수정하지 않았다.

## 생성한 파일 (`main-merge-recheck/` 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`, `after/`
  - `git.txt`, `status.txt`, `shared-cache.txt`, `target-hashes.txt`, `merge.txt`, `staged-name-status.txt`
  - before에는 `hashes.txt`, after에는 `changed-files.txt`
- `logs/run1/`: 두 파일의 `.cmd`와 `.log`. Git 무시 대상이다.
