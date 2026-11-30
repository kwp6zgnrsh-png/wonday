# farm-apply main 통합 후 단위 테스트 재검증

- 검증일: 2026-11-30
- 검증자: Claude (독립 검증, 운영 코드 미수정)
- 결론: **지정 8개 파일 128개 테스트 모두 통과(종료 코드 0). 운영 코드 결함 없음 → FIX_REQUEST.md 미작성.**

## 1. 작업 위치 확인

| 항목 | 예상 | 실제 |
|---|---|---|
| 저장소 | `C:\Users\HCB\Desktop\wonday` | 동일 |
| 브랜치 | `farm-apply` | `farm-apply` |
| HEAD | `41f1f6d306612ee4b1e820499c1f2c3cd7908f65` | 동일 |
| 첫째 부모 | `18a8fea` (APP-02 프런트 연결) | `18a8feada7eb3a182f02b618fbeaf8984a6df4cb` |
| 둘째 부모 | `9ada341` (통합한 main) | `9ada341ba35b7fed7e5dbe7ff2fb96bd9250f13d` |

- 추적 파일의 미커밋 변경은 없었다. 기존 미추적 자료(farm-api 검증 자료, `2026-11-30-farm-job-list/main-integration-recheck/` 등)는 그대로 두었다.
- 다른 worktree 3개(`farm-insurance-guide`, `farm-signup`, `work-early-end`)는 목록만 확인했고 건드리지 않았다.
- 참고: 이전 APP-02 검증 기록(`../VERIFICATION_REPORT.md`, `../run1-*.txt`)과 `tests/farm-apply-*.mjs`는 커밋 `18a8fea`에 포함되어 있다(검증자가 커밋한 것이 아님). 이번 작업에서 해당 파일은 수정·이동하지 않았다.

## 2. 실행 명령

```
cd C:\Users\HCB\Desktop\wonday\user-web
node --test tests/farm-job-list-app.test.mjs tests/farm-login-app.test.mjs tests/insurance-auth-app.test.mjs tests/insurance-product-app.test.mjs tests/insurance-platform-app.test.mjs tests/insurance-enrollment-app.test.mjs tests/insurance-claim-app.test.mjs tests/insurance-salary-reward-app.test.mjs
```

- 실행 정보: `run1-command.txt` (브랜치·HEAD·Node 버전·시작/종료 시각·종료 코드)
- 전체 출력: `run1-output.txt` (마지막 줄에 종료 코드)
- 실행 횟수: 1회(run1). 재실행 없음.
- 모든 HTTP는 기존 jsdom·모의 fetch·가짜 타이머로 처리했고 실제 서버 요청은 없었다.

## 3. 파일별 결과 (이번 run1만 집계)

| 파일 | 실행 | 성공 | 실패 | 제외(skip/todo) |
|---|---:|---:|---:|---:|
| `farm-job-list-app.test.mjs` | 10 | 10 | 0 | 0 |
| `farm-login-app.test.mjs` | 14 | 14 | 0 | 0 |
| `insurance-auth-app.test.mjs` | 22 | 22 | 0 | 0 |
| `insurance-product-app.test.mjs` | 9 | 9 | 0 | 0 |
| `insurance-platform-app.test.mjs` | 21 | 21 | 0 | 0 |
| `insurance-enrollment-app.test.mjs` | 16 | 16 | 0 | 0 |
| `insurance-claim-app.test.mjs` | 15 | 15 | 0 | 0 |
| `insurance-salary-reward-app.test.mjs` | 21 | 21 | 0 | 0 |
| **합계** | **128** | **128** | **0** | **0** |

Node 요약: `tests 128 / suites 7 / pass 128 / fail 0 / cancelled 0 / skipped 0 / todo 0`, 종료 코드 0.

파일별 개수 산정 방법: spec 출력에는 파일명이 없다.
- 농업 2개 파일은 최상위 describe 이름으로 나눴다(`farm-job-list-app` 3개 그룹 6+2+2, `farm-login-app` 4개 그룹 2+4+2+6).
- 보험 6개 파일은 describe 없이 최상위 test만 있어, 출력에서 파일별로 연속된 구간(각 파일의 첫 테스트~마지막 테스트 이름)으로 나눴다. 반복문으로 만든 테스트(예: auth 2개 반복×2, salary-reward 4개 판정 반복)를 포함한 소스상 개수와 구간 개수가 모두 일치했다.

이 수치는 main 통합 후 이번 실행만의 결과다. 통합 전 APP-02 기록(5개 파일 187개)이나 과거 기능 수치와 합산하지 않았고, 이번에 실행하지 않은 농업 독립 테스트를 다시 검증한 것으로 보지 않는다.

## 4. 통합 영향 결과 (자동 테스트)

### 농업
- 로그인·역할·세션 복원·로그아웃: `farm-login-app` 14개 통과(기존 체험 로그인 제거, 서버 회원 연결, 로그아웃, 다른 앱 이동·회원가입·보험 그룹).
- 근로자 공고 목록·상세·다음 페이지·찜, 고용주에게 근로자 공고 목록 API를 호출하지 않음: `farm-job-list-app` 목록·찜 그룹 통과.
- 날짜 선택만으로는 POST 없음 → 지원 버튼으로 POST 201 → 접수 결과·토스트 → 목록·상세 재조회: `farm-job-list-app` 상세 연결 그룹 통과.
- 후속 조회 실패에도 접수 결과 유지, 같은 요청 재확인 200: 같은 그룹 통과.
- 앱 전환 시 보험 쪽과 섞이지 않음: `farm-login-app` "다른 앱 이동·회원가입·보험" 그룹 통과.

### 보험
- 로그인·세션 재확인·최초 복원·대기 동작 재개/취소: `insurance-auth-app` 22개 통과.
- 상품 목록·상세·판매 종료 재조회: `insurance-product-app` 9개 통과.
- 계정 연동(국내/외국인, 409·503 구분, 관리자·미로그인 비호출, 언마운트 시 늦은 완료 무시): `insurance-platform-app` 21개 통과.
- 실제 가입·MY 계약 조회·늦은 홈 조회 결과가 다른 회원 건수를 덮어쓰지 않음: `insurance-enrollment-app` 16개 통과.
- 청구 홈 건수·진행 목록·상태 필터·상세·관리자/미로그인 비호출(main 신규): `insurance-claim-app` 15개 통과.
- 리워드 자격 확인(직접 확인 시에만 POST, 판정 4종, 다른 회원 로그인 후 이전 결과·요청 키 재사용 없음, 관리자/미로그인 미제공)(main 신규): `insurance-salary-reward-app` 21개 통과.

## 5. 소스로만 확인한 내용 (실행 검증 아님)

| 확인 항목 | 방법 | 결과 |
|---|---|---|
| 충돌 표식 | `user-web/src/App.tsx`, `App.css`, `user-web/README.md`, 루트 `README.md`에서 `^<<<<<<<`, `^=======`, `^>>>>>>>` 검색 | 없음 |
| App.tsx 병합 결과 | `git diff 9ada341 41f1f6d -- user-web/src/App.tsx` | main 대비 차이는 `FarmPostingDetail`의 `onApplied` 콜백 추가(4줄)뿐. 콜백은 `farmPostingQuery.refresh()` 후 201이면 "지원 접수를 완료했어요.", 아니면 "최초 접수 결과를 확인했어요." 알림 |
| README 병합 결과 | `git diff 9ada341 41f1f6d -- user-web/README.md` | 농업 공고 절에서 "실제 지원 접수 연결은 후속 범위" 문구를 APP-02 지원 연결 설명과 `docs/farm-apply-api.md` 링크로 바꾼 1줄만 다름. 보험 절은 main과 같음 |
| 농업 모듈 병합 전후 동일 | `git diff --quiet 18a8fea 41f1f6d` | `farmApplyApi.ts`, `useFarmApplication.ts`, `FarmPostingDetail.tsx`, `farmJobApi.ts`, `useFarmJobQuery.ts`, `farmAuthApi.ts` 모두 같음. `tests/farm-*` 도 같음 |
| 보험 모듈 main과 동일 | `git diff --stat 9ada341 41f1f6d -- user-web` | 보험 소스·테스트 파일이 차이 목록에 없음(= main과 같음). 차이는 농업 지원 관련 파일·문서·APP-02 검증 기록뿐 |
| 농업·보험 회원/세션 분리 | `App.tsx` 검색 | 농업은 `useFarmAuth`(`farmAuth`)와 `farmMember.id`로 `useFarmPostingList`·`FarmPostingDetail key`를 구분. 보험은 `useInsuranceAuth`(`insuranceAuth.member.id`)로 `useInsuranceClaims`, `InsuranceSalaryReward`, `InsurancePlatformLink`, `InsuranceEnrollment`, `InsuranceContractList`, `InsuranceClaimList`의 key·인자를 구분. 공통 회원 상태를 함께 쓰는 코드는 찾지 못함 |
| 근로자 목록 조회 조건 | `App.tsx:312` | `app === "farm" && farmLogin && role === "WORKER" && !farmAuth.operation`일 때만 회원 ID 전달(아니면 `null`) |

Security 체인, CSRF 실제 동작, 프록시, DB, 실제 브라우저 동작은 이 표로 검증한 것이 아니다.

## 6. 실행하지 않은 범위

- 병합에서 변경되지 않은 농업 독립 테스트: `farm-apply-api`, `farm-apply-hook`, `farm-job-screens`, `farm-job-api`, `farm-job-query` (요청대로 미실행. 병합 전후 소스·테스트 동일은 소스로만 확인)
- 보험 독립 API 테스트(`insurance-claim-api`, `insurance-salary-reward-api` 등)
- Java·관리자 웹 테스트, demo 준비 테스트, SQL 검증
- 전체 테스트, 커버리지, 빌드, 린트
- 통합·E2E·실제 브라우저 테스트, 서버·Docker·DB 실행
- 여러 탭 동시 지원, 실제 서버의 요청 키 처리

## 7. 결함·관찰

- 실패 0건으로 운영 코드 결함이나 낡은 테스트 준비는 발견되지 않았다. FIX_REQUEST.md는 만들지 않았다.
- 통합 전 APP-02 보고서의 관찰 사항(POST 401의 결과 미확정 분류, 접수 후 상세 재조회 세션 오류 시 결과 영역 숨김, 새로고침 후 요청 키 미복구)은 관련 소스가 바뀌지 않았으므로 그대로 유효하며, 이번에 새로 검증한 것은 아니다.

## 8. 사용자 직접 확인 (자동 결과와 별개)

이번 요청에 새 수동 확인 내용은 없다. 통합 전 사용자가 직접 확인한 201·200·409·재지원은 `../VERIFICATION_REPORT.md`의 기록이며 이번 자동 결과에 포함하지 않는다.

## 9. 새로 만들거나 변경한 파일

새로 만든 파일(모두 이 폴더):
- `MAIN_INTEGRATION_RECHECK_REPORT.md`
- `run1-command.txt`
- `run1-output.txt`

변경한 파일: 없음. 운영 코드·테스트·mock·의존성·설정은 수정하지 않았고, 커밋·푸시하지 않았다.
