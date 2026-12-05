# 안내 문구·README D-1·D-2 수정 후 재검증 (2026-12-05)

## 결론

D-1·D-2 모두 해소를 확인했다. 이번 실행에서 영향 테스트 3파일은 125/125, user-web 전체 테스트는 6,504/6,504 통과했다. lint와 build(타입 검사 포함)도 통과했다. 새 결함은 없고, 수정 범위 밖의 기존 문제 1건을 관찰 사항 O-4로 남긴다.

이전 기록(`../RECHECK_REPORT.md`, 6,503/6,504)과 이번 결과는 서로 다른 실행이므로 합산하지 않는다.

## 대상과 상태

- worktree: `C:\Users\HCB\.codex\worktrees\farm-region-editor-focus\wonday`
- 브랜치: `codex/farm-region-editor-focus`
- HEAD: `51a0b75c8ca1246ef03c6649e7177e92eb5dc90f`
- MERGE_HEAD 없음. 스테이징 0건. 인덱스 해시는 전후 같다.
- 수정 파일 5개(+10/−10). 목록은 `before/unstaged-name-status.txt`에 있다.
  - `user-web/README.md`
  - `FarmPostingDetail.tsx`
  - `FarmApplicants.tsx`
  - `tests/farm-applicants-screen.test.mjs`
  - `tests/farm-job-screens.test.mjs`
- 이전 검증의 `after/target-hashes.txt`와 비교하면 이번에 달라진 파일은 `README.md`와 `farm-job-screens.test.mjs` 2개다. 나머지 3개와 package 파일은 같다.
- 실행 환경은 Node v26.13.1, npm 11.20.0으로 CI와 같은 Node 버전이다.

## 실행 결과 (이번 실행만)

| 순서 | 명령 | 결과 | 로그 |
| --- | --- | --- | --- |
| 1 | `node --test tests/farm-applicants-screen.test.mjs` | 54/54 통과, exit 0 | `logs/run1-affected/` |
| 1 | `node --test tests/farm-applicants-app.test.mjs` | 6/6 통과, exit 0 | `logs/run1-affected/` |
| 1 | `node --test tests/farm-job-screens.test.mjs` | 65/65 통과, exit 0 | `logs/run1-affected/` |
| 2 | `npm.cmd test` | 6,504개 중 6,504개 통과·0개 실패·0개 skip, exit 0, 149초 | `logs/run2-npm-test/` |
| 3 | `npm.cmd run lint` | 오류·경고 없음, exit 0 | `logs/run3-lint/` |
| 4 | `npm.cmd run build` | `tsc -b`와 `vite build` 성공, exit 0 | `logs/run3-build/` |

- 테스트는 이름 필터 없이 파일 전체를 실행했다.
- 환경 변수는 `FARM_TEST_VITE_CACHE_DIR=<이 기록 폴더>/.vite-cache-tmp`와 `FARM_TEST_VITE_CONFIG_LOADER=runner`를 사용했다. 임시 캐시는 실행 후 삭제했다.
- build는 500 kB 초과 청크 경고를 출력한다. 이 경고는 기존과 같고 실패가 아니다.

## 확인 항목

### D-1

해소됐다.

- `farm-job-screens.test.mjs:398`은 이제 다음 정규식으로 검사한다. 최종 마침표까지 포함한다.
  - `/최초 접수 결과예요\. 이후 선정·취소 상태는 내 근무의 지원 상세에서 확인해 주세요\./`
- 이 기대값은 화면의 `FarmPostingDetail.tsx:165` 문구와 정확히 같다.
- diff는 해당 1줄뿐이다. 같은 테스트(381행)의 다른 단언은 그대로 유지된다.
  - POST 0회·1회
  - 오름차순 본문과 조건 버전
  - UUID v4 요청 키
  - 지원 번호·회차·접수 당시 상태·접수 시각
  - 선정 상태 오해 표시 없음
  - 상세 재조회 2회, 완료 콜백 201
  - 선택 해제, 모의 근무 내역 없음
- 옛 문구 "지원 내역에서 확인"을 기대하는 곳은 `tests`·`src` 어디에도 없다.

### D-2

해소됐다.

- README의 두 곳 모두 화면의 검색 조건을 지역·품목·작업군·날짜·시간으로 적는다.
  - 190행: 공고 목록·상세 연결
  - 311행: 공고 서버 검색 절
- 두 곳 모두 "API는 검색어(q)를 지원하지만 현재 화면에는 입력란이 없다"고 따로 적는다. 이 설명은 코드와 일치한다.
  - `farmServerSearch.ts:12`는 `q`가 있을 때만 전송한다.
  - `FarmServerSearchControls.tsx`에는 검색어 입력이 없다.
- 두 절 사이에 서로 어긋나는 설명은 없다.
- 이번 변경으로 추가된 링크 `docs/farm-job-server-search-api.md`는 존재하고, 링크 설명 "서버 검색·지역 보완 계약"과 내용이 맞는다.

### README의 나머지 변경 줄

이전 검증과 같은 내용이고, 이번에도 확인했다.

- 다음 기능은 연결 상태가 실제와 맞는다. 미구현 기능을 연결됐다고 쓴 표현은 없다.
  - 지원 취소와 조건 재확인: `FarmApplicationHistory.tsx`의 패널과 `App.tsx`의 연결
  - 지원자별 보기와 선정 처리: `FarmPostingApplicants`와 `FarmApplicantSelection`의 사용처
  - 등록 후 본인 공고 조회 이동: `FarmJobCreate.tsx`의 "내 공고 확인" 버튼
- 변경된 줄의 링크는 모두 존재하는 문서를 가리킨다.

### 유지 사항

- 읽기 전용 지원자 화면(`FarmApplicants.tsx`)의 변경은 문구 1줄이다. 이 화면에 쓰기 버튼은 추가되지 않았다.
- 근로자의 조건 재확인과 고용주의 선정 역할 구분은 유지된다.
- 다음 검사의 단언은 변경되지 않았다. 해당 파일의 diff는 문구 1줄뿐이고, 테스트 결과는 모두 통과다.
  - 연락처 숨김
  - 예상하지 않은 요청 없음
  - 계정 보호
- 변경은 문구·문서·그에 맞춘 기대값으로 한정된다. 필터·skip·기대값 완화는 없다.

## 관찰 사항

- **O-4 (기존 문제, 이번 수정 범위 밖):** README 327행의 링크 `docs/testing-prompts/2026-12-04-farm-notifications-home/01-employer-notifications.md`가 가리키는 파일이 없다.
  - HEAD와 `origin/main`에 같은 줄이 이미 있다.
  - 두 브랜치 모두 `testing-prompts` 경로가 없다.
  - 이번 diff는 이 줄을 바꾸지 않았다. 이번 D-2 판정에는 영향이 없다.
- **O-1 (이전과 같음):** 직접 `createServer`를 쓰는 테스트 6개는 이 worktree의 캐시를 갱신했다.
  - 갱신된 경로: `node_modules/.vite`, `.vite-temp`
  - build는 `dist/`와 `node_modules/.tmp/*.tsbuildinfo`를 갱신했다.
  - 모두 이 worktree 안의 무시 대상이고 스테이징하지 않았다. 시각은 `before/`·`after/generated-mtimes.txt`에 있다.
- **O-2·O-3:** 이전 기록과 같다. 이번에 다시 판단하지 않았다.

## Git 상태 전후

- 추적·미추적 파일 해시를 전후로 비교했다. 기록 폴더를 제외하면 변경된 파일이 없다(`after/changed-files.txt`가 비어 있다).
- 다음 항목은 전후가 같다.
  - `status`
  - unstaged 목록
  - diff 해시 `0868e68d…`
  - 대상 파일 해시
- 이번 기록 폴더는 상위 폴더 `2026-12-05-farm-copy-readme-cleanup/`와 함께 미추적 상태다. `logs/`는 `.gitignore`에 따라 무시된다.
- 브랜치 전환·스테이징·커밋·푸시는 하지 않았다.
- 다른 worktree와 제품 코드·테스트는 수정하지 않았다.

## 검증하지 않은 것

- 실제 브라우저·Playwright(CI의 E2E 단계 포함)
- 서버 기동, 실제 DB, 통합 테스트
- 실제 지도 키·도메인
- 운영 사이트
- 문서 링크 대상 문서의 본문 전체 정확성. 존재 여부와 제목·주제 일치만 확인했다.
- `npm ci`를 새로 하지 않았다. 기존 `node_modules`를 그대로 사용했다.
- main과 통합한 상태에서의 결과
