# 맞춤 설정 I-1 API mock 누락 수정 재검증 (2026-12-04)

## 결론

I-1은 해결됐습니다. 수정된 원본 두 파일이 모두 통과했습니다(20/20, 15/15). 새 결함은 없습니다.

이번 결과는 수정된 원본 파일을 새로 실행한 것입니다. `latest-main-recheck/repro/` 사본의 통과 결과는 쓰지 않았습니다.

## 작업 폴더 상태 (전과 후 같음, 예상과도 같음)

| 항목 | 값 |
|---|---|
| 폴더 | `C:\Users\HCB\.codex\worktrees\farm-preferences\wonday` |
| 브랜치 | `codex/farm-preferences` |
| HEAD | `36021f96` |
| MERGE_HEAD | `27becf48` (PR #139를 포함한 main, 병합 커밋 대기) |
| 미해결 충돌 | 0개 |
| 스테이징 | 497개 |
| 인덱스 해시 | `b32a7f9f…` |

- 병합 완료·병합 취소·스테이징 변경·커밋·푸시는 하지 않았습니다.
- 제가 바꾼 파일은 없습니다(`after/changed-files.txt` 비어 있음). `git status` 목록도 전후가 같습니다(`before/status.txt`, `after/status.txt`).
- 기존 보고서와 재현 사본(`latest-main-recheck/`)은 건드리지 않았습니다.
- 공유 `node_modules/.vite`·`.vite-temp` 시각은 전후가 같습니다(10:18).

## 1. 테스트 변경 대조 (읽어서 확인)

비교 기준: 인덱스(스테이징된 수정 전 내용). `--ignore-cr-at-eol`로 비교했습니다. 비교 결과는 `logs/diff-*-vs-index.txt`에 있습니다.

| 파일 | 추가 | 삭제 | 바뀐 내용 |
|---|---|---|---|
| `farm-preferences-app.test.mjs` | 2 | 0 | 주석 1줄, `GET /api/farm/me/resume` → 미등록 이력서·version 0 |
| `farm-resume-app.test.mjs` | 3 | 0 | 주석 1줄, `GET /api/farm/me/job-preferences` → 미등록 조건·version 0, `GET /api/farm/job-search/options` → 빈 지역·품목 |

- **지운 줄 없음:** 두 파일 모두 추가만 있습니다. 테스트 이름·기대값·스크롤 검증은 그대로입니다.
- **예상 밖 요청 검사 유지:** 두 `afterEach`는 바뀌지 않았습니다.
  - preferences-app: `/api/farm/` 요청 중 `job-postings/mine`을 뺀 예상 밖 요청이 0개여야 함
  - resume-app: `/api/farm/` 예상 밖 요청이 0개여야 함
- **상대 기능 요청은 명시적으로 모의:** 이번 mock은 정확한 주소로 등록됐습니다. 예상 밖 요청을 걸러 내는 조건을 넓히지 않았습니다.
- **사본과 같은 응답:** 추가된 mock 본문은 `latest-main-recheck/repro/`의 사본과 같습니다.
- **생략 없음:** 두 파일에 `skip`·`only`·`todo`는 0건입니다.
- **운영 코드:** 스테이징되지 않은 소스 수정은 `FarmServerPreferences.tsx`, `useFarmPreferences.ts` 두 개입니다. 이 두 파일은 이전 P140-1 수정분입니다. `latest-main-recheck` 때 기록한 해시와 같아서, I-1 수정 때 바뀌지 않았습니다.

## 2. 실행 결과

환경 변수:

- `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-preferences/i1-recheck/.vite-cache-tmp` (끝난 뒤 지움)
- `FARM_TEST_VITE_CONFIG_LOADER=runner`

명령은 user-web 폴더에서, 파일마다 따로 실행했습니다.

| 명령 | 종료 코드 | 전체 | 통과 | 실패 | 취소 | 생략 | todo | 로그 |
|---|---|---|---|---|---|---|---|---|
| `node --check tests/farm-preferences-app.test.mjs` | 0 | - | - | - | - | - | - | logs/node-check.log |
| `node --check tests/farm-resume-app.test.mjs` | 0 | - | - | - | - | - | - | logs/node-check.log |
| `node --test tests/farm-preferences-app.test.mjs` | 0 | 20 | 20 | 0 | 0 | 0 | 0 | logs/run1/farm-preferences-app.log |
| `node --test tests/farm-resume-app.test.mjs` | 0 | 15 | 15 | 0 | 0 | 0 | 0 | logs/run1/farm-resume-app.log |

전체 수는 이전 실패 때와 같습니다(20개, 15개). 줄어든 테스트는 없습니다.

## 3. 요청 항목 확인

| 항목 | 결과 | 근거 |
|---|---|---|
| 이전에 실패한 preferences-app 9개 통과 | 통과 | 예상 밖 요청으로 실패했던 8개와 "이력서 편집은 기존대로 열림(팀원 화면 유지)" 모두 통과 |
| 이력서가 올바른 서버 화면으로 열림 | 통과 | "이력서 편집은 기존대로 열림": `이력서·경력` 폼이 나타나고, 맞춤 설정 조회는 0번 |
| 맞춤 설정이 서버 편집기로 열림 | 통과 | "[회귀 D-2] MY에서 키보드로 맞춤 설정을 열면 키보드 위치가 편집기 안에 있어야 함" |
| 스크롤 검증 유지 | 통과 | "[회귀 R-4] 서버 이력서 폼을 열 때 기존 화면 스크롤 복원": 맞춤 설정 이동 스크롤, 입력창 스크롤 대상·`instant`, 다시 열 때 요약 칸 초점 |
| 기존 정보 보호 기대값 유지 | 통과 | "복귀에서 로그아웃 / 다른 회원 / 고용주 확인 …" 3개, R-4의 PUT 0번 확인 |
| 상대 기능 GET을 명시적으로 모의, 예상 밖 요청 검사 유지 | 통과 | 1절 대조, 두 파일 모두 `afterEach` 통과 |

## 참고 (결함 아님)

- R-4의 첫 확인은 "맞춤 설정"을 눌렀을 때 스크롤이 1번 이상 일어났는지만 봅니다. 어느 편집기가 열렸는지는 보지 않습니다. 맞춤 설정 편집기가 열리는지는 preferences-app의 D-2 검사가 확인합니다.
- mock은 미등록·빈 선택지 응답 한 가지뿐입니다. 두 화면이 서로 영향을 주지 않는다는 점은 이 기본값으로만 확인했습니다.

## 한계

- 실행한 테스트는 이 두 파일뿐입니다. 훅·화면·API 테스트, Java·Flyway·통합·브라우저 테스트, 전체 npm test는 실행하지 않았습니다.
- 타입 검사와 린트는 이번 범위가 아니어서 실행하지 않았습니다.
- 실제 서버·DB·브라우저에서는 확인하지 않았습니다. 테스트는 jsdom과 가짜 fetch로 돌아갑니다.
- 1회 실행 결과입니다. 이전 결과와 합산하지 않았습니다.
- 이 기록 폴더 `i1-recheck/`가 새로 생겼습니다.
