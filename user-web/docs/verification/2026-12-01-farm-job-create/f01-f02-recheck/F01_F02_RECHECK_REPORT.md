# 재검증 보고서: 공고 등록 F01·F02, 검색 타이머 정리, 줄바꿈 의존 테스트

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-job-create\wonday`, 브랜치 `codex/farm-job-create`, HEAD `c77124f` + 미커밋 변경
수정 기록: `../F01_F02_FIX.md`

이 결과는 이번 재검증 실행만의 수다. 이전 공고 등록 검증(296개·108개), WORK-01, 다른 재검증 결과와 합산하지 않는다. 이전 보고서·로그(`../VERIFICATION_REPORT.md`, `../FIX_REQUEST.md`, `../OBSERVATIONS.md`, `../node-*`, `../java-*`)는 수정하지 않았다.

## 1. 시작 전 상태(예상과 일치)

| 항목 | 예상 | 실제 |
|---|---|---|
| 폴더 | farm-job-create worktree | `C:/Users/HCB/.codex/worktrees/farm-job-create/wonday` |
| 브랜치 | codex/farm-job-create | codex/farm-job-create |
| HEAD | c77124f | c77124fc13fb61dc8fc255615d7b5c894ab86f1f |
| 병합 대기 | 아님 | MERGE_HEAD 없음, 미해결 0 |
| 스테이징 | 없음 | `git diff --cached` 0건 |
| 구현·테스트 변경 | 미커밋 | 수정 10개(` M`), 미추적 다수(`??`) |

## 2. 실행 결과

### 2.1 프런트(지정 4개 파일만)

명령·시각·종료 코드: `node-run1-command.txt`, 출력: `node-run1-output.txt`

| 파일 | 예상 | 실행 | 통과 | 실패 |
|---|---:|---:|---:|---:|
| farm-job-create-api.test.mjs | 27 | 27 | 27 | 0 |
| farm-job-create-hook.test.mjs | 19 | 19 | 19 | 0 |
| farm-job-create-app.test.mjs | 19 | 19 | 19 | 0 |
| farm-kakao-map.test.mjs | 34 | 34 | 34 | 0 |
| 합계 | 99 | 99 | 99 | 0 |

- 러너 요약: tests 99, pass 99, fail 0, cancelled 0, skipped 0, todo 0, 종료 코드 0.
- 파일별 수는 출력의 상위 블록을 소스의 describe 이름에 대응시켜 셌고, 소스의 `test(` 개수와도 같다.

### 2.2 백엔드(줄바꿈 수정 2개 클래스만)

명령·결과 수: `java-run1-command.txt`, 출력: `java-run1-output.txt`

| 클래스 | 실행 | 실패 | 오류 | skip |
|---|---:|---:|---:|---:|
| WorkApplicantsDemoPageTest | 3 | 0 | 0 | 0 |
| MyApplicationsDemoPageTest | 4 | 0 | 0 | 0 |

- `./gradlew unitTest --offline --rerun --tests …`, 종료 코드 0, `BUILD SUCCESSFUL`. 수는 `build/test-results/unitTest` XML(17:06:09)에서 읽었다.
- 요청문의 백엔드 지시가 "백엔드는 다음"에서 끊겨 있었다. 수정 기록에 적힌 두 클래스만 실행했고, 다른 백엔드 테스트·전체 테스트는 실행하지 않았다. 실행 뒤 사용자가 "두 클래스면 충분"이라고 확인했다.

## 3. 수정별 확인

### F01 (성공 뒤 세션 확인 실패)

- 수정 전 증거: 원래 실행(`../node-run1-output.txt` 132·133·403~425행)에서 두 테스트가 todo로 실패했다. 실제 경고는 세션 만료 안내뿐이었고(`"…로그인 상태를 확인해 주세요.HTTP 401"`), '로그인 상태 확인' 뒤 새 양식이 열렸다.
- 수정 후: 같은 두 테스트가 todo 없이 통과한다.
  - "내 공고에서 (먼저) 확인" 안내와 '내 공고에서 등록 결과 확인' 버튼이 보인다.
  - 같은 고용주로 다시 확인돼도 양식이 열리지 않거나 비활성이다. POST는 1회다.
- 추가된 훅 테스트 2개도 통과한다.
  - 201 뒤 세션 만료 → memberId가 null을 거쳐 같은 회원으로 복원돼도 unknown이 유지된다. null 동안 결과·안내가 없고, 재제출·reset으로 풀리지 않는다.
  - 다른 회원에게는 editing 상태에 안내·결과가 없다. 원래 회원으로 돌아오면 차단이 복원된다.
- 소스 확인: 미확정 안내는 훅의 React 상태(회원 ID별 객체)에만 보관한다. 수정된 운영 파일에 localStorage·sessionStorage·indexedDB·cookie 사용이 없다.

### F02·검색 타이머

- 수정 전 증거: 원래 실행(`../node-run1-output.txt` 246·433행)에서 todo로 실패했다. 상태 문구에 "주소를 검색하고 있어요."가 남았다.
- 수정 후: 같은 테스트가 todo 없이 통과한다.
- 추가 3개 통과: 주소 변경·언마운트·pagehide 때 검색 타이머(`TIMEOUT`)가 즉시 지워지고, 늦은 응답이 위치를 확정하거나 검색 중 문구를 되살리지 않는다.
- 이 3개는 위치 선택 구성 요소의 Geocoder 검색 타이머를 본다. 공유 SDK 로더의 로딩 타이머 정책은 기존 로더 테스트가 그대로 통과한다.

### 줄바꿈 의존 테스트

- 변경은 두 파일 각각 1줄이다. `Files.readString(...)` 결과에 `.replace("\r\n", "\n")`만 붙였고, 경로·역할·선언 순서·거절 검사는 그대로다.
- 이 worktree의 `SecurityConfig.java` 작업 사본은 CRLF다(Node로 셈: 304줄 모두 CRLF, 단독 CR 0). 따라서 이번 실행이 CRLF 경로를 실제로 거쳤다.
- 수정 전 증거: 원래 검증(`../java-run1-output.txt`)에서 같은 환경의 두 테스트가 줄바꿈 때문에 실패했다(이전 보고서 E-1).
- 참고: Git Bash의 `grep -c $'\r'`은 이 파일에서 0을 보고해 잘못된 수를 냈다. CR 수는 Node로 다시 셌다.

## 4. 테스트 변경 검토(기대값 약화 여부)

세션 기록에서 검증자가 작성한 원본 테스트를 다시 만들어 현재 파일과 비교했다(줄끝 차이 무시).

| 파일 | 기존 테스트 변경 | 추가 |
|---|---|---|
| api | 없음 | 없음 |
| app | F01 테스트 2개에서 `{ todo }` 옵션만 제거. describe 이름·주석만 변경, 본문·단언 동일 | 없음 |
| kakao-map | F02 테스트 1개에서 `{ todo }` 옵션만 제거. describe 이름·주석만 변경, 본문·단언 동일 | 타이머 정리 3개 |
| hook | 없음(`submit→start/submitAndWait`는 이전 검증 때 검증자가 고친 것) | 회원별 보존 2개 |

삭제·skip·기대값 완화는 없다.

## 5. 결함·관찰

- 새 운영 결함: 찾지 못했다. 새 FIX_REQUEST는 만들지 않았다. `../FIX_REQUEST.md`의 F01·F02는 위 회귀 테스트 통과로 단위 테스트 범위에서 해소를 확인했다. 원래 파일은 기록 보존을 위해 고치지 않았다.
- 관찰 R-1: 미확정 차단은 훅 상태에만 있으므로, 훅을 가진 구성 요소가 다시 만들어지거나 페이지를 새로 고치면 사라진다. 수정 기록이 범위 밖으로 명시한 기존 제한이며, App 테스트에서 탭 이동 뒤 유지되는 것은 확인했다.
- 관찰 R-2: 다른 회원 격리 테스트는 다른 회원의 상태가 editing이고 안내·결과가 없음을 본다. 다른 회원이 실제로 새 공고를 등록하는 흐름까지는 이 테스트에서 실행하지 않았다.

## 6. 보존

실행 전후를 비교했다.

- 운영 파일 467개(`user-web/src`, `farm-api/src/main`, `.github`)의 해시가 같다.
- 인덱스 해시 `443dec50…a690`가 같다. 스테이징 0, HEAD `c77124f`, 브랜치·병합 상태가 같다.
- `git status --porcelain` 출력이 같다. 새 기록 폴더는 이미 미추적인 검증 폴더 안에 있다.
- 검증자가 바꾼 파일: 이 폴더의 기록 5개만 있다. 테스트·운영 코드는 바꾸지 않았다.
- 그 밖의 부산물: `farm-api/build`의 테스트 결과(무시 대상 빌드 출력)가 새로 생겼다.
- 하지 않은 것
  - fetch·pull·브랜치 전환·병합·reset·stash·스테이징·커밋·푸시
  - 원래 `Desktop\wonday`와 다른 worktree 접근
  - `.env`·키·토큰 읽기, 실제 카카오·서버·DB 사용

## 7. 검증 범위 밖

- 모의 fetch·모의 카카오 SDK·jsdom의 단위 테스트다. 실제 브라우저, 실제 카카오 지도, 실제 서버·DB·Security 체인, 운영 동작은 검증하지 않았다.
- 페이지 전체 새로고침 뒤의 미확정 보존은 범위 밖이다(수정 기록 명시).
- GitHub CI는 실행하지 않았다. 로컬 통과와 CI 통과는 다르다.
