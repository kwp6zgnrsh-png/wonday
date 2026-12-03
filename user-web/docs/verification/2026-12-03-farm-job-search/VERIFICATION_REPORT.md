# 공고 서버 검색과 지역 코드 보완 단위 검증 (2026-12-03)

판정: **수정 필요.** 서버와 일괄 도구는 통과했다. 프런트에서 결함 3건(중간 2, 낮음 1)을 재현했다. 자세한 내용은 [DEFECTS.md](DEFECTS.md).

- 작업 폴더 `C:\Users\HCB\.codex\worktrees\farm-job-search\wonday`
- 브랜치 `codex/farm-job-search`, HEAD `342d90f423f0e7267fe453e44b3b206b899d33c0` (전후 동일), staged 0, Git index 해시 동일
- 기능 코드(`user-web/src`, `farm-api/src/main`, `farm-api/scripts`)와 기존 검증 기록: 전후 해시 동일. 바뀐 것은 테스트 파일뿐이다(`after/changed-files.txt`).

## 최종 결과

숫자는 파일별 최종 실행이다. 서로 다른 실행을 합산하지 않았다.

| 서버 새 범위 (exit 0) | 통과/전체 |
|---|---|
| JobPostingSearchPolicyTest (받은 테스트) | 4/4 |
| JobPostingSearchRulesTest (새) | 54/54 |
| WorkerJobPostingSearchServiceTest (새) | 9/9 |
| PostingRegionApiTest (새) | 28/28 |
| WorkerJobPostingSearchApiTest (새) | 13/13 |
| SearchRegionCatalogTest (새) | 12/12 |

서버 기존 24개 클래스: 630/630 (exit 0, 한 번의 실행). 고치기 전 같은 24개: 583/630 (T-2).

| 프런트 새 범위 | 통과/전체 | exit |
|---|---|---|
| server-search-model (받은 테스트) | 4/4 | 0 |
| server-search-api (새) | 72/72 | 0 |
| server-search-hook (새) | 58/62, D-1 4건 | 1 |
| server-search-screen (새) | 48/55, D-2 4건·D-3 3건 | 1 |
| server-search-app (새) | 24/25, D-2 1건 | 1 |
| server-search-batch-tool (새) | 36/36 | 0 |

| 프런트 기존 (모두 exit 0) | 통과/전체 | 고른 이유 |
|---|---|---|
| farm-job-query | 22/22 | 목록 훅 변경 |
| farm-job-api | 101/101 | 목록 요청 변경 |
| farm-job-list-app | 11/11 | 근로자 App 변경 (고치기 전 10/11) |
| farm-job-screens | 52/52 | 카드·목록 화면 변경 (고치기 전 51/52) |
| farm-job-create-api | 30/30 | 등록 본문 변경 |
| farm-job-create-hook | 29/29 | 등록 흐름 |
| farm-job-create-model | 24/24 | 지역 필수 (고치기 전 23/24) |
| farm-job-create-app | 22/22 | 등록 화면 변경 (고치기 전 21/22) |
| farm-employer-app | 18/18 | 고용주 상세 변경 |
| farm-work-group-update-app | 54/54 | 같은 상세의 잠금·세션 오류 합산 |
| farm-work-group-only | 12/12 | 작업군 등록 계약 |

서버 기존 대상 이유: 공고 등록·조회·오류 변환·위치·작업군 테스트와, 저장소 인터페이스 변경으로 함께 고쳐진 테스트다. `server-3-existing.log`의 `--tests` 목록과 같다.

## 확인한 동작

- 검색: 여섯 조건의 OR/AND, 같은 일정의 날짜·시간, 한쪽 시간, 다음 날 종료, 시간 역전, 서버 시각, 정원 충족 포함, 글자·단어 제한, Unicode 공백, 리터럴 특수문자, 걸러낸 뒤 페이지·hasNext·ID 역순, 400, 역할.
- 화면 검색: 조건 변경 시 첫 페이지, 늦은 첫·다음 페이지 응답 폐기, 중복 거르기 없음, 일치 날짜 표시, 상세 전체 일정, 초기화, 회원 변경 시 조건·결과 숨김.
- null 보존: 지역 없는 공고는 조회해도 null이고, 저장 전에는 값이 생기지 않는다. 신규 등록은 지역이 없으면 저장하지 않는다.
- 충돌·초안: 409·403·400·404·415에서 초안 유지와 잠금, 비교 실패 유지, 비교 성공 뒤 새 확인·최신 버전으로만 저장.
- 미확정: 최초 본문만 다시 보내고 자동 재전송은 없다. 반영 확인과 저장 성공을 구분한다. 이전 성공과 새 미확정·충돌을 함께 보존한다. 예외는 D-1.
- 숨김: 다른 고용주·같은 ID 근로자·로그아웃에서 숨김·중단·늦은 응답 무시. 같은 회원 복구 때 자동 PUT·자동 창 없음.
- 수명: 세션 확인 일시 실패·부모 재조회로 PUT을 끊지 않는다. 이탈·숨김·해제에서는 중단한다.
- 창: 소유권, 중복 준비, Tab/Shift+Tab, Escape, 초점 복귀. 예외는 D-2.
- 일괄 도구: 임시 폴더와 가상 입력만 사용했다. 생성 SQL은 글자로만 확인했고 어떤 DB에도 실행하지 않았다.

## 작성·변경한 테스트

- 새 파일: 서버 5개, 프런트 5개와 공용 픽스처 1개(`farm-job-server-search-support.mjs`).
- 기대값·픽스처 보완: T-1~T-3의 8개 파일. 받은 상태 사본은 `before/*.txt`.
- `farm-login-support.mjs`: 환경 변수 `FARM_TEST_VITE_CONFIG_LOADER`를 지정할 때만 Vite 설정 읽기 방식을 바꾼다. 지정하지 않으면 예전과 같다.

## 환경 제약

- `node_modules`는 원래 폴더로 연결되어 있어 테스트 실행에는 그 설치를 읽어야 한다. 읽기만 했다.
- Vite 기본 방식은 `node_modules/.vite-temp`에 임시 파일을 쓴다. 이를 피하려고 `FARM_TEST_VITE_CONFIG_LOADER=runner`로 실행했다. `.vite`, `.vite-temp` 폴더의 수정 시각은 전후 동일하다.
- Vite 캐시는 검증 전용 임시 폴더를 썼고 끝난 뒤 지웠다.
- Vite를 직접 만드는 테스트(farm-search, farm-employer-jobs 등)는 공유 폴더에 쓸 수 있어 실행하지 않았다.
- Gradle은 `--offline`으로 이 worktree의 `farm-api`에서만 실행했다. 사용자 공용 Gradle 캐시를 사용했다.

## 검증하지 않은 범위

실제 DB(V18 적용, SQL 검색 결과·정렬 규칙·동시 저장 잠금), FlywayMigrationTests 실행, 실제 보안 필터·CSRF·HTTP 통합, 생성 SQL 실행, 실제 브라우저, 카카오 지도, 공식 지역 원본과의 대조, 위에 없는 다른 App 테스트, 전체 테스트.

## 기록

`COMMANDS.md`, `logs/`(최종 실행), `logs/as-received/`와 `logs/server-3a-existing-as-received.log`(고치기 전), `logs/authoring/`(테스트 작성 중 오류, 판정 제외), `evidence/`(서버 XML), `before/`, `after/`.
