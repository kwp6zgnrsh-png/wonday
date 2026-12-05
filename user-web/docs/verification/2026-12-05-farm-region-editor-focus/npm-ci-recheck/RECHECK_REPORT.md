# 검색 지역 보완 창 Alt+Tab 초안 유지: 의존성 설치 후 재검증 (2026-12-05)

## 결론

- **설치**: `user-web`에서 `npm.cmd ci`를 실행해 성공했다(종료 코드 0, 200개 패키지).
  - `package.json`, `package-lock.json`, npm 설정은 바뀌지 않았다.
- **테스트**: 지정한 2개 파일을 각각 전체 실행했다.

  | 파일 | 결과 |
  |---|---|
  | `farm-job-server-search-hook.test.mjs` | 98/98 통과 |
  | `farm-job-server-search-screen.test.mjs` | 140/140 통과 |

  - 실패·취소·건너뜀은 0이고, 두 파일 모두 종료 코드 0이다.
- **결함**: 없음.
- 이전 보고서(`../RECHECK_REPORT.md`)는 의존성이 없어 테스트를 실행하지 못한 정적 검토였다. 이번 결과가 이 수정본의 첫 실행 결과다.
- 이 결과는 jsdom과 모의 fetch를 쓴 훅·화면 단위 테스트다. 실제 브라우저·서버·DB 검증은 하지 않았다.

## 작업 대상

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-region-editor-focus\wonday` |
| 브랜치 | `codex/farm-region-editor-focus` (요청과 일치, 전환하지 않음) |
| HEAD | `009a3ee92c41bc44f5160f3d14a71af2ae81f110` |
| 스테이징 | 0 |
| 미커밋 수정 | 훅, 패널, 테스트 2개 |
| 추적 안 됨 | `docs/farm-region-editor-focus.md`, 이전 검증 기록 |

대상 5개 파일의 sha256은 이전 기록(`../before/target-hashes.txt`)과 같다. 즉 이전 정적 검토 이후 수정본은 바뀌지 않았다.

## 의존성 설치

### 설치 전 확인

- `user-web/node_modules`는 설치 전에 존재하지 않았다.
  - 따라서 다른 worktree를 가리키는 junction·심볼릭 링크가 아니다.
  - 설치 뒤 PowerShell의 `LinkType`도 비어 있어, 일반 폴더다.
- `package.json`의 `scripts`에는 `dev`, `build`, `lint`, `test`, `preview`, `test:browser`만 있다.
  - `preinstall`·`install`·`postinstall`·`prepare` 같은 lifecycle script는 없다.
- `package-lock.json`(lockfileVersion 3)에서 설치 스크립트가 있는 패키지는 `fsevents` 2.3.3 하나뿐이다.
  - macOS 전용 선택 의존성이라 Windows에서는 설치되지 않는다.
  - 서버·DB·테스트를 실행하는 설치 스크립트는 없다.
- `user-web/.npmrc`와 사용자 `.npmrc`가 없고, `npm config list`에도 사용자 지정 값이 없다.
- 버전: npm 11.20.0, Node v26.13.1

### 실행

```
cd user-web
npm.cmd ci
```

| 항목 | 값 |
|---|---|
| 결과 | `added 200 packages, and audited 201 packages in 44s` |
| 종료 코드 | 0 |
| 주요 버전 | vite 8.3.8, react 19.3.1, react-dom 19.3.1, jsdom 26.1.0 |
| 경고 | `whatwg-encoding@3.1.1` deprecated, `npm audit` 보고 2건(low 1, critical 1) |

- audit 결과는 조치하지 않았다. `npm audit fix`를 실행하면 잠금 파일이 바뀌므로 실행하지 않았다.
- 설치는 이 worktree의 `user-web/node_modules`에만 했다. 다른 worktree의 `node_modules`나 캐시에는 접근하지 않았다.

## 테스트 실행

```
cd user-web
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-region-editor-focus/wonday/user-web/docs/verification/2026-12-05-farm-region-editor-focus/npm-ci-recheck/.vite-cache-tmp \
FARM_TEST_VITE_CONFIG_LOADER=runner \
node --test tests/<파일>
```

- 캐시 설정 지원 여부: `tests/farm-login-support.mjs`의 `viteServer()`가 두 환경 변수를 지원한다. 지원 여부는 이전 기록에서 확인했다.
- 실행 방식
  - 파일마다 별도 프로세스로 순서대로 실행했고, 이름 필터는 쓰지 않았다.
  - 환경 변수는 실행 프로세스에만 지정했다.
- 캐시 처리
  - 임시 캐시(약 2.7MB)는 실행 뒤 삭제했다.
  - `node_modules/.vite`·`.vite-temp`는 생기지 않았다. 캐시 격리가 의도대로 동작했다.

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | todo | 종료 코드 | 시간 |
|---|---|---|---|---|---|---|---|---|
| farm-job-server-search-hook.test.mjs | 98 | 98 | 0 | 0 | 0 | 0 | 0 | 약 1.9초 |
| farm-job-server-search-screen.test.mjs | 140 | 140 | 0 | 0 | 0 | 0 | 0 | 약 4.8초 |

공통 검사도 매 테스트 뒤에 통과했다.

- 화면 파일의 `afterEach`(40~44행)
  - 예상 밖 요청 없음(`fx.unexpected`)
  - 콘솔 오류 없음
  - 언마운트 뒤 모달 소유권 없음(`farmEmployerModalOwners`)
  - `[inert]` 0개
- 훅 파일의 `afterEach`(27행)
  - 남은 타이머 없음
  - 예상 밖 요청 없음

## 중점 검증별 결과 (실행한 테스트 기준)

### 1. 초안 복원

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| blur에서 지역 선택·편집 초안 보관, 같은 고용주 확인 뒤 복원 | 화면 "창 전환은 지역 선택을 보관하고 같은 고용주 확인 후 편집기로 복원, 확인 체크는 초기화" | 통과 |
| 확인 단계였어도 체크 해제, 재동의 전 저장 차단 | 같은 테스트: `box().checked === false`, "저장 내용 확인" 버튼 disabled | 통과 |
| 복귀만으로 지역 GET·PUT 없음 | 같은 테스트: PUT 0회, 지역 GET 1회(복귀로 증가하지 않음). "미확정 저장의 창 전환은…": PUT 1회 유지 | 통과 |
| 탭 숨김 뒤 복귀에서도 초안 복원 | 화면 "탭 숨김에도 지역 선택은 보관하고 visible 복귀 확인 뒤 복원" | 통과 |
| 복귀 확인 500 뒤 재확인 성공 시 복원 | 화면 "복귀 확인 500은 초안을 가린 채 보관하고 재확인 성공 뒤 복원" | 통과 |

### 2. 개인정보·계정 보호

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| 이탈·인증 대기·실패 중 주소·지역·결과 숨김 | 화면 "창 전환은…"(blur 뒤 주소 없음, 확인 대기 중 창 없음), "복귀 확인 500…"(실패 중 주소 없음), 훅 "blur는 전송 중 PUT…"(`states` 비어 있음) | 통과 |
| 늦은 세션 응답·배경 인증 복원이 숨김을 해제하지 않음 | 훅 "blur는 전송 중 PUT…"(`restoreVerifiedSession` 뒤 `ready=false`), 훅 "blur 뒤 늦은 세션 확인은 자료를 다시 표시하지 않고 다음 focus에서 확인" | 통과 |
| 다른 고용주·같은 ID 근로자·로그아웃에서 이전 창 미복원 | 화면 "편집 중 창 전환 후 다른 고용주/근로자 역할/로그아웃 확인은 이전 창·주소·지역을 복원하지 않음" 3건(소유권 없음, 같은 고용주로 돌아온 뒤에도 자동 복원 없음). 기존 "저장 중 …", "[D-4 보강] 조회 중 변경 뒤 …" 각 3건 | 통과 |

### 3. 요청·이력 보존

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| 일반 blur에서 승인된 PUT 유지 | 훅 "blur는 전송 중 PUT과 최초 본문을 유지…", 화면 "저장 중 blur는 PUT을 유지하고…" | 통과 |
| 배경 성공은 같은 회원 재확인 전까지 숨김 | 위 두 테스트(완료 뒤에도 "최근 저장 응답" 없음 → focus 확인 뒤 표시) | 통과 |
| 초안·이전 성공·미확정·최초 본문 보존 | 훅 "blur는 전송 중 PUT…"(`request()`와 같은 본문), 훅 "blur는 지역 GET만 취소하고 늦은 응답은 원래 초안을 덮지 않음"(초안 유지, `current.version===0`), 화면 "미확정 저장의 창 전환…" | 통과 |
| 재확인은 사용자 조작으로만 같은 본문 전송 | 화면 "미확정 저장의 창 전환…"(복귀 뒤 PUT 1회 유지, 재확인 버튼을 눌러야 두 번째 PUT, 본문 동일), 기존 "[D-4 보강] … 재확인 본문 유지" | 통과 |
| pagehide·탭 숨김·언마운트 중단 정책 | 훅 "pagehide → 중단·숨김, 복귀 뒤 미확정", "탭 숨김 → 중단, 해제 → 중단", "훅 해제 → 전송 중 PUT 중단". 화면 "pagehide → 창 닫힘·PUT 중단…" | 통과 |
| 취소된 GET의 늦은 응답이 초안을 덮거나 창을 열지 않음 | 훅 "blur는 지역 GET만 취소하고…", 화면 "[D-2 보강] 409/미확정: 비교 준비 중 blur/pagehide → … 늦은 응답·복귀로 창이 열리지 않음" 4건 | 통과 |

### 4. 모달 정리

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| 숨김 중 포커스 트랩·inert 해제 | 화면 "창 전환은…": blur 뒤 `[inert]` 0개, 숨긴 편집기 소유권은 유지 | 통과 |
| 복원 시 모달 중복 없음 | 같은 테스트와 "탭 숨김…", "복귀 확인 500…", "미확정 저장…": `dialogs() === 1` | 통과 |
| 실제 닫기·계정 차단·언마운트 뒤 소유권 없음 | 계정 변경 3건(`!farmEmployerModalOwners.has(document)`). 공통 `afterEach`: 모든 테스트의 언마운트 뒤 소유권 없음·`[inert]` 0개 | 통과 |

### 기대값 유지

- 기존 기대값 변경은 3곳이다. 이전 정적 검토에서 확인한 내용과 같다.
  - blur 중단 기대를 pagehide로 옮겼다.
  - blur에서 저장을 유지한다는 반대 기대는 새 테스트가 단언한다.
- 공통 `afterEach` 검사(예상 밖 요청·콘솔 오류·소유권·inert·타이머)와 계정 보호 기대값은 바뀌지 않았다. 매 테스트에서 실행됐다.

## 이전 관찰 F-1~F-4 재분류

| 관찰 | 이번 테스트로 확인된 것 | 여전히 확인되지 않은 것 |
|---|---|---|
| F-1 재확인 GET(로그인·토큰) 대기 중 일반 blur | pagehide에서의 같은 상황: "[D-1 보강] 재확인 … 대기 중 페이지 이탈 → 늦은 404·복귀 뒤에도 미확정 유지" 2건 통과 | blur에서의 같은 상황은 테스트가 없다. 화면·훅 단위 테스트로 추가할 수 있는 공백이다(브라우저 불필요) |
| F-2 탭 숨김 시 패널 유지 vs 요청 중단 | 훅의 탭 숨김 PUT 중단, 화면의 탭 숨김 초안 복원(저장 전) 통과 | 저장 진행 중 탭 숨김 → 중단 → 미확정 → 복귀 시 화면 표시는 테스트가 없다. 단위 테스트로 추가 가능 |
| F-3 숨김 중 모달 소유권 유지 | 숨김 중 소유권 유지와 inert 해제, 500 뒤 재확인 성공 시 복원, 언마운트 시 해제 통과 | 이탈 뒤 세션 오류가 계속될 때 다른 고용주 모달과의 상호작용은 테스트가 없다 |
| F-4 focus 이벤트에 의존한 `foreground` 복귀 | jsdom의 blur/focus/visibilitychange 순서에서는 통과 | 실제 브라우저(Alt+Tab·캡처 도구·OS별 이벤트 순서)는 **실제 브라우저 검증 필요** |

## 결함·관찰 사항

- **결함:** 없음. 설치 실패도 없다.
- 관찰(단순 관찰, 수정 요구 아님):
  - **G-1. `npm ci` 보고에 audit 취약점 2건(low 1, critical 1)이 있다.**
    - 잠금 파일 기준의 기존 상태이며, 이번 수정과는 무관하다.
    - 조치하지 않았다. 필요하면 별도로 `npm audit`을 검토해야 한다.
  - **G-2. 위 표의 F-1·F-2 공백은 지정된 두 파일 범위 안에서 단위 테스트로 보완할 수 있다.** F-4만 실제 브라우저 검증이 필요하다.
  - **G-3. `user-web/.gitignore`의 `logs` 규칙 때문에 이 기록의 `logs/` 폴더가 Git에서 무시된다.**
    - 이전 기록의 `logs/`도 같다.
    - 기록을 커밋하려면 강제로 추가해야 한다.

## 미검증 범위

- 지정한 2개 외 테스트, 전체 테스트, 타입 검사·빌드·lint
- 실제 브라우저(F-4), 서버·DB·인증 연동, 통합 테스트

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256·스테이징 수 | 같음 (스테이징 0) |
| `git status --porcelain -uall` (이 폴더 제외) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,176개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일). 이전 검증 기록 포함 |
| 대상 5개 파일, `package.json`, `package-lock.json`, 이전 `RECHECK_REPORT.md` sha256 | 같음 (`target-hashes.txt`) |
| `git diff --check` | 종료 코드 0 |

- 검증 기록 외에 새로 생긴 것은 Git 무시 대상인 `user-web/node_modules/`(이번 설치)뿐이다.
- 제품 코드·테스트·기존 검증 기록은 수정하지 않았다.
- 다른 worktree는 건드리지 않았다.
- 브랜치 전환·main 통합·reset·clean·stash·스테이징·커밋·푸시는 하지 않았다.

## 생성한 파일 (`npm-ci-recheck/` 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`, `after/`
  - `git.txt`, `status.txt`, `shared-cache.txt`, `target-hashes.txt`
  - before에는 `hashes.txt`, after에는 `changed-files.txt`
- `logs/`: Git 무시 대상
  - `npm-ci.cmd`, `npm-ci.txt`
  - `run1/<파일>.cmd`, `run1/<파일>.log` (2개 파일)
