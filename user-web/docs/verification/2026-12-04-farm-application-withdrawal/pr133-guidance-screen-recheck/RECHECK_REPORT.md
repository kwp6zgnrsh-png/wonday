# PR #133 안내 문구 테스트 수정 재검증 (2026-12-04)

## 결론

수정이 맞습니다. 테스트 기대 문구가 실제 화면 문구와 똑같고, 테스트 57개가 모두 통과했습니다. 결함은 없습니다.

## 작업 폴더 상태 (검증 전과 후가 같음)

| 항목 | 값 |
|---|---|
| 폴더 | `C:\Users\HCB\.codex\worktrees\farm-application-withdrawal\wonday` |
| 브랜치 | `codex/farm-application-withdrawal` |
| HEAD | `33238099` (`test(farm): 지원 취소 통합 후 찜 App 세션 mock 보완`) |
| MERGE_HEAD | 없음 |
| 스테이징 | 0개 |
| 인덱스 해시 | `fea12129…` |

- 커밋하지 않은 수정은 `user-web/tests/farm-condition-confirmation-screen.test.mjs` 하나입니다. 다른 작업자가 한 것이고, 그대로 두었습니다.
- 제가 바꾼 파일은 없습니다(`after/changed-files.txt`가 비어 있음).
- `git status` 목록도 검증 전과 후가 같습니다.

## 1. 문구 대조 (코드를 읽어서 확인)

- **화면 코드**: `src/domains/farm/components/FarmApplicationHistory.tsx` 209행
  `상세 조회만으로 조건에 동의하거나 지원을 취소하지 않아요. 확정 후 근무 취소는 별도 절차예요.`
- **테스트 기대값**: 정규식 `/상세 조회만으로 조건에 동의하거나 지원을 취소하지 않아요\. 확정 후 근무 취소는 별도 절차예요\./`
  - 마침표를 `\.`로 처리해 "아무 글자"가 아니라 진짜 마침표만 맞도록 했습니다.
  - 따라서 화면 문장 전체와 글자 하나까지 같아야 통과합니다.
- 예전 문구 "지원 취소·근무 취소 연결은 준비 중이에요"는 화면 코드에 더 이상 없습니다. 그래서 예전 기대값은 지금 화면과 맞지 않았고, 고쳐야 하는 상태였습니다.
- 화면 코드(`user-web/src`)는 HEAD와 차이가 없습니다(`logs/src-diff-vs-head.txt`가 비어 있음). 운영 코드는 바뀌지 않았습니다.

## 2. 테스트 변경 범위

- `git diff --numstat` 결과는 2줄 추가, 2줄 삭제입니다. 테스트 이름 1줄과 기대 문구 1줄뿐입니다.
- 같은 테스트에 있던 다른 확인은 그대로 남아 있습니다.
  - 필터의 "전체" 버튼
  - "과거 지원 회차 보기" 버튼
  - "조건 재확인 요청 연결은 준비 중" 문구가 없어야 한다는 확인
- 파일 안에 `skip`, `only`, `todo`는 없습니다(0건). 지운 테스트도 없습니다.

## 3. 실행 결과

설정한 환경 변수:

- `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-application-withdrawal/pr133-guidance-screen-recheck/.vite-cache-tmp` (끝난 뒤 지움)
- `FARM_TEST_VITE_CONFIG_LOADER=runner`

명령은 user-web 폴더에서 실행했습니다.

| 명령 | 종료 코드 | 전체 | 통과 | 실패 | 취소 | 생략 | todo | 로그 |
|---|---|---|---|---|---|---|---|---|
| `node --check tests/farm-condition-confirmation-screen.test.mjs` | 0 | - | - | - | - | - | - | logs/node-check.log |
| `node --test tests/farm-condition-confirmation-screen.test.mjs` | 0 | 57 | 57 | 0 | 0 | 0 | 0 | logs/run1.log |

- 테스트 묶음(suite)은 12개이고, 실행에 약 19초 걸렸습니다.
- 바뀐 테스트 "기간·상태 필터·목록·과거 회차 보기·지원 취소 안내 유지"는 통과했습니다.

## 한계

- 이 테스트 파일 하나만 실행했습니다. 다른 테스트 파일, 전체 npm test, 통합 테스트, 브라우저 테스트는 실행하지 않았습니다.
- 실제 브라우저와 서버에서 문구가 보이는지는 확인하지 않았습니다. 이 테스트는 jsdom(가짜 브라우저)과 모의 응답으로 돌아갑니다.
- CI는 다시 돌리지 않았습니다.
- 공유 `node_modules/.vite`와 `.vite-temp`의 시각은 검증 전과 후가 같습니다(10:18).
- 이 기록 폴더 `pr133-guidance-screen-recheck/`가 새로 생겼습니다.
