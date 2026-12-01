# 재검증 보고서: PR #76 최신 main 통합(병합 커밋 전) 영향 단위 테스트

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-job-create\wonday`, 브랜치 `codex/farm-job-create`

이 결과는 병합 커밋 전의 작업 트리(충돌 해결·스테이징 완료 상태)를 대상으로 한 이번 실행만의 수다. 통합 전 PR #76 재검증(111개), PR #75 재검증(84개·54개), 다른 기능 결과와 합산하지 않는다. 상위 폴더의 기존 기록은 수정하지 않았다.

## 1. 시작 전 상태(예상과 일치)

| 항목 | 예상 | 실제 |
|---|---|---|
| 경로 | farm-job-create worktree | `C:/Users/HCB/.codex/worktrees/farm-job-create/wonday` |
| 브랜치 | codex/farm-job-create | 같음 |
| HEAD | 022f99f | `022f99fbcec74955465c26f4d59a1fe02cdd7753` |
| MERGE_HEAD | bad31f9(origin/main, PR #75 병합 포함) | `bad31f9940d1dde63b90912726b39df04f90f9ec` = `origin/main`, "Merge pull request #75 …" |
| 충돌 | 해결 | 미해결 0 |
| 스테이징 | 완료 | 스테이징 93개, 미스테이징 0 |

- 이 worktree의 git 메타데이터는 원래 저장소의 `.git/worktrees/wonday` 아래에 있다. MERGE_HEAD·MERGE_MSG 확인은 git 명령으로 읽기만 했다.
- 원래 wonday의 작업 파일에는 접근하지 않았다.

## 2. 실행 결과

명령·시각·종료 코드: `node-commands.txt`

| # | 파일 | 실행 | 통과 | 실패 |
|---|---|---:|---:|---:|
| 1 | farm-job-create-api.test.mjs | 27 | 27 | 0 |
| 2 | farm-job-create-hook.test.mjs | 28 | 28 | 0 |
| 3 | farm-job-create-model.test.mjs | 22 | 22 | 0 |
| 4 | farm-job-create-app.test.mjs | 22 | 22 | 0 |
| 5 | farm-kakao-map.test.mjs | 39 | 39 | 0 |
| 6 | farm-applicants-api.test.mjs | 24 | 24 | 0 |
| 7 | farm-applicants-screen.test.mjs | 54 | 54 | 0 |
| 8 | farm-applicants-app.test.mjs | 6 | 6 | 0 |
| 9 | farm-employer-app.test.mjs | 18 | 18 | 0 |
| | 합계 | 240 | 240 | 0 |

- 러너 요약: tests 240, pass 240, fail 0, cancelled 0, skipped 0, todo 0, 종료 코드 0.
- 지정한 9개 파일이 모두 있었다. 그 밖의 테스트·전체·통합·백엔드 테스트는 실행하지 않았다.
- 파일별 수는 출력의 상위 블록을 describe 이름으로 대응시켜 셌다.
  - 같은 describe 이름 "상세"가 6번과 9번 파일에 함께 있어, 이 두 파일만 소스의 `test(` 개수로 보정했다(24, 18).
  - 7번은 반복문으로 만드는 테스트 때문에 소스 개수(48)보다 실행 수(54)가 많다.

## 3. 테스트 변경 검토

이번 재검증에서 검증자는 테스트를 바꾸지 않았다. 병합된 파일을 이전 검증 때의 파일과 비교했다(줄 끝 CR 무시).

| 파일 | 비교 대상 | 결과 |
|---|---|---|
| 1~5 job-create·map | PR #76 재검증이 끝났을 때의 사본 | 내용 같음 |
| 6~8 applicants | PR #75 재검증(54개)이 끝났을 때의 사본 | 내용 같음 |
| 9 farm-employer-app | HEAD(022f99f)·MERGE_HEAD(bad31f9) | 두 쪽의 검증자 갱신을 모두 유지(아래) |
| farm-login-support.mjs | HEAD·MERGE_HEAD | 코드 같음, 주석만 바뀜(관찰 O-1) |

`farm-employer-app.test.mjs`의 자동 병합 결과

- HEAD 대비 차이는 main의 WORK-01 갱신 1건이다.
  - 지원 현황 버튼: "준비 중" 비활성 → "날짜 선택" 활성
  - 누르면 공고 선택 목록만 보이고, 모의 명단·상태 필터·지원자 조회가 없다.
- MERGE_HEAD 대비 차이는 PR #76의 공고 등록 갱신 1건이다.
  - "아직 저장되지 않았어요" → 선택지 실패 시 양식 잠김
  - 빈 양식은 입력 오류 안내, POST 없음
- 두 갱신의 이전 기대·바꾼 기대·유지한 보호 단언 주석이 모두 남아 있다. 기대값 약화는 없다.

## 4. 중점 확인 결과

| 요청 항목 | 결과 | 근거 |
|---|---|---|
| 공고 등록이 이전 저장 차단 화면으로 되돌아가지 않음 | 통과 | 정적: `src`에 "아직 저장되지 않았어요" 없음, App.tsx가 `FarmJobCreate`·`useFarmJobCreation` 사용. 실행: 9번의 공고 등록 테스트, 4번 전체 |
| 선택지·등록 POST·CSRF·세션 확인·중복 제출 방지 | 통과 | 1·2·4번(CSRF 관련 12개, 중복·같은 틱 6개 등) |
| 미확정 등록이 단순 목록 조회·재로그인으로 풀리지 않음 | 통과 | 4번 "내 공고 확인만으로는 차단 유지…", F01 회귀(같은 고용주 재확인 뒤에도 새 등록 안 열림), 2번 회원별 보존·null 경유 복원 |
| 본인 공고·최초 요청 내용 확인 뒤 새 폼에서 별개 공고 제출 | 통과 | 2·4번 PR #76 복구 테스트(새 POST 본문이 새 제목) |
| 최초 POST 재전송 없음 | 통과 | 2·4번(복구 구간 GET만, POST 수 유지) |
| 검색 결과·수동 핀·드래그·폼 제출이 상세 지도와 같은 범위 | 통과 | 5번 경계·바깥(위·아래 경계, 위도·경도 각각), 3번 제출 변환 경계·상세 지도 사용 |
| 범위 밖 좌표에서 기존 확정 무효화 | 통과 | 5번 새 계약 테스트·드래그·클릭, 4번 범위 밖 이동 뒤 POST 없음 |
| 내 공고 → 공고 상세 → 날짜별 지원자 목록·상세·연락처 | 통과 | 8번 진입 경로, 9번 지원 현황 진입, 7번 목록·상세·연락처 |
| PR #75 탭 숨김 즉시 제거·복귀 세션 확인·늦은 응답 차단·전체 번호 자동 복구 금지 | 통과 | 7번 "탭 복귀 시 지원자 자료 보호"와 "재검증 보완" 전체, 연락처 포커스 이탈·늦은 응답 테스트 |
| 과거 재확인 시각을 최신 조건 확인일시로 표시하지 않음 | 통과 | 7번 버전 2/최신 3, null 버전, 동일 버전, 확인일시 없음 4개 |
| 공통 도우미가 실제 .env·.env.local·셸 키를 주입하지 않음 | 통과 | 정적: `viteServer()`는 `envDir:false`와 `VITE_*` 제거. 확인 스크립트: 셸 `VITE_*`가 있고 `user-web\.env.local` 파일이 있는 상태에서 노출 `VITE_*` 키 0개, 가짜 키를 넘기면 그 1개만. 실행: 5번 "지도 키 미설정" 통과(키가 주입됐다면 실패) |

- 정적 확인: 병합 결과 `useFarmApplicants.ts`에는 main의 ESLint 보완(`visible=state?.owner===owner?state:null`)이 들어 있다.
- 선정 기능(`useFarmSelection`·`farmSelectionApi`) 소스는 들어오지 않았다.

## 5. 결함·관찰

- 운영 결함은 찾지 못했다. FIX_REQUEST는 만들지 않았다.
- **관찰 O-1:** 충돌 해결에서 `farm-login-support.mjs`의 `viteServer()` 위 검증자 주석이 바뀌었다.
  - 두 갈래의 "이전: createServer 기본값(.env* 자동 로드)" 기록이 일반 설명 두 줄로 대체됐다. 코드(`envDir:false`, `VITE_*` 제거, 가상 값만 사용)는 양쪽과 같다.
  - 변경 전후 기록은 `../VERIFICATION_REPORT.md`와 WORK-01 검증 기록에 남아 있다.
- **관찰 O-2:** `user-web\.env.local` 파일이 이 worktree에 있다. 내용은 열지 않았다. 4절의 확인처럼 테스트에는 주입되지 않는다.
- **관찰 O-3:** 테스트의 Vite 서버는 이 worktree의 `user-web\node_modules\.vite` 캐시를 갱신한다. 무시 대상 빌드 캐시이며 스테이징·인덱스에는 영향이 없다(6절).

## 6. 보존

실행 전후를 비교했다.

- HEAD `022f99f`, MERGE_HEAD `bad31f9`, MERGE_MSG 해시, 브랜치가 같다.
- 인덱스 해시 `b8ccd12a…568e`가 같다.
- `git diff --cached --name-status`(93개) 목록이 같다. 미해결 0, 미스테이징 0이다.
- 운영 파일 471개(`user-web/src`, `farm-api/src/main`, `.github`)의 해시가 같다.
- `git status` 차이는 새 기록 폴더 `main-integration-recheck/`(미추적) 하나뿐이다.
- 검증자가 바꾼 파일은 이 폴더의 기록뿐이다. 테스트·운영 코드는 바꾸지 않았다.
- 로그 줄 끝 공백: `node-run1-output.txt` 0줄, CR 0. 정리하지 않았다.
- 하지 않은 것
  - 원래 wonday·선정 worktree 접근
  - 실제 카카오 API·외부 SDK·실제 키·`.env.local` 열람
  - 실제 서버·DB·마이그레이션 사용
  - 통합·전체·백엔드 테스트
  - 브랜치 전환·추가 병합·병합 취소·reset·checkout·restore
  - 스테이징 변경·커밋·푸시

## 7. 검증 범위 밖

- 모의 fetch, 모의 카카오 SDK, jsdom으로 돌린 단위 테스트다. 실제 브라우저·카카오 지도·서버·DB·Security 체인은 검증하지 않았다.
- 대상은 병합 커밋 전의 작업 트리다. 병합 커밋 뒤의 GitHub CI 결과는 확인하지 않았다. 로컬 통과와 CI 통과는 다르다.
- tsc·ESLint·공백 검사는 작업 측 보고이며 이번에 다시 실행하지 않았다.
- main에서 들어온 다른 팀원 변경 중 이 9개 파일이 다루지 않는 기능은 검증 범위 밖이다.
