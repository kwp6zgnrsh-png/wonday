# P3 문서 수정 2건 정적 확인 (2026-12-05)

- 확인자: Claude. 문서 diff와 관련 프런트·서버 소스를 읽기만 했습니다. 제품 코드, 테스트, 문서는 수정하지 않았습니다. 이 `p3-doc-static/` 폴더만 추가했습니다.
- 다음은 실행하지 않았습니다: 테스트, 컴파일, 빌드, 서버, 브라우저, DB, HTTP 요청.
- 작업 경로: `C:\Users\HCB\.codex\worktrees\farm-remove-backend-demo\wonday` (실제 경로를 확인함)
- 브랜치: `codex/farm-remove-backend-demo`
- HEAD: `ee767fe72777164db937d29be6d26b856a18d28f`
- 스테이징 0개, MERGE_HEAD 없음
- 확인 대상 문서 두 개의 수정 시각은 2026-12-05 14:02이며, 이번 확인 중에는 바뀌지 않았습니다.
- 이 결과는 정적 확인일 뿐입니다. 기존 48개 통과나 O-2 재검증(148개)과 합산하지 않으며, 수동 흐름의 성공을 보장하지 않습니다.

## 1. 결론

| 문서 | 결과 |
|---|---|
| `user-web/docs/farm-app-history-api.md` | 절차의 선행 조건, 서버 정책, 화면 표시와 **모순 없음**. 화면 문구와 다른 이름 2곳(관찰 H-1) |
| `user-web/docs/farm-signup-api.md` | 근로자 MY 계좌와 고용주 조회 제한의 구분, 후속 통합 검증 항목이 **서버·프런트 소스와 일치**. 수정된 6번 절차에 계좌 저장의 필수 단계인 "1원 체험 인증"이 빠져 있음(S-1, 문서 보완 제안) |

- 두 문서 모두 삭제된 demo 화면·자동 생성 계정·사례 표 없이 이해할 수 있습니다.
- 두 문서 모두 수동 절차와 통합 검증을 "실행하지 않은 항목"으로 명시합니다. 이미 실행한 결과와 혼동하지 않습니다.
- `git diff --check`는 종료 코드 0입니다.
- O-2 변경은 수정하지 않았습니다.

## 2. P3-1: `farm-app-history-api.md` 조건 비교 절차

| 확인 항목 | 결과 | 근거 |
|---|---|---|
| 삭제된 자료 없이 이해 가능 | 가능 | 버튼별 순서의 '조건 비교'가 새 절(`### 기존 시연 데이터 없이 조건 비교 확인`)을 가리킴. "삭제된 시연 준비 화면이나 사례 표를 사용하지 않는다"를 명시. 사례 표 참조 문구가 제거됨 |
| 계정 준비 | 맞음 | 정식 가입은 `role`을 받아 고용주·근로자 모두 생성(`SignupService` 62·81행). 별도 창으로 세션을 분리하라는 안내는 타당 |
| 공고 등록 → 근로자 지원 | 맞음 | 고용주 MY의 '공고 등록'(`FarmDiscovery.tsx` 306~308행). 근무 09:00~17:00·휴게 12:00~13:00은 일반적인 일정 형식 |
| 일정 수정의 선행 조건 | 서버 정책과 일치 | `WorkScheduleUpdateService` 72~93행: 모집 취소 아님, **확정 근무 0건**(`SCHEDULE_ALREADY_CONFIRMED`), **기존 시작이 서버 현재보다 미래**(`WORK_ALREADY_STARTED`), **변경 후 시작도 미래**(`SCHEDULE_START_NOT_FUTURE`), 같은 공고의 근무일 중복 없음. 문서의 "다른 지원자를 선정하지 않은 상태", "충분히 미래인 날짜", "변경 후 시작도 서버 현재보다 미래"는 이 조건들과 맞음. 지원 대기 상태의 지원자가 있어도 수정이 막히지 않으므로 3번의 "지원 대기로 둔다"와 충돌 없음 |
| 프런트 수정 흐름 | 일치 (이름 차이 H-1) | `FarmEmployerPostingDetail.tsx` 121행 → `FarmScheduleUpdatePanel`. 버튼 순서: '날짜·시간 수정' → 입력 → '변경 내용 확인' → 확인 화면 → '일정 수정 확정'. 확인 화면에 "기존 지원자는 변경된 최신 조건을 다시 확인해야 해요" 안내가 있음(193행). 프런트도 확정 근무·시작 경과·변경 후 시작 비미래를 먼저 막음(`farmScheduleUpdateModel.ts` 59~67행, 패널 127행). 문서의 "사용자의 확인을 거쳐 저장"과 맞음 |
| 같은 지원 ID의 지원 당시·최신 조건 비교 | 맞음 | 지원 상세(`FarmApplicationHistory.tsx`)에 다음이 표시됨: "지원 번호 {applicationId}"(183행), "지원 당시 조건 버전 … · 최신 조건 버전 …"(186행), '지원 당시 조건'·'최신 모집 조건' 비교 패널(193~194행), 변경 항목 표시. 서버는 수정 시 기존 지원·일정 ID를 바꾸지 않고(`WorkScheduleUpdateService` 110행 주석), 조건 버전과 이력만 늘림(103~107행) |
| 재확인 필요 안내 | 맞음 | 목록 카드의 "조건 변경 · 최신 조건 재확인 필요"(`FarmApplicationHistory.tsx` 39행). 6번의 "조건 재확인 버튼을 누르지 않음"과 "조회만으로 동의·취소가 되지 않아야 함"은 기존 '조회 외 동작' 안내와 일관됨 |
| 실행 여부 표현 | 적절 | "이번 문서 수정에서 실행한 검증 결과는 아니다", "별도의 수동 검증 결과로 기록한다" |
| 개인정보 | 적절 | 기록에 이름·연락처·인증 정보를 남기지 말라고 명시 |

**관찰 H-1 (문서 문구, 경미):**
- 3번과 5번의 "지원 ID"는 화면에 **"지원 번호"** 로 표시됩니다.
- 4번의 "해당 날짜의 일정 수정"은 실제 버튼 이름이 **'날짜·시간 수정'**(저장 버튼은 '일정 수정 확정')입니다.
- 수정 제안: "지원 번호", "'날짜·시간 수정' → '변경 내용 확인' → '일정 수정 확정'"처럼 화면 문구를 그대로 쓰면 찾기 쉽습니다.
- 참고: 비교 패널은 시각을 `YYYY-MM-DD 09:00:00` 형식으로 보여줍니다. 문서의 09:00~17:00과 뜻은 같습니다.

## 3. P3-2: `farm-signup-api.md` 근로자 MY 계좌와 고용주 계좌 저장 구분

| 확인 항목 | 결과 | 근거 |
|---|---|---|
| MY 계좌 확인은 근로자 기준 | 맞음 | 근로자 MY에만 서버 계좌 카드가 연결됨(`App.tsx` 1403~1405행, `!isEmployer && farmMember` 조건으로 `FarmServerSalaryAccountCard` 생성). 고용주에게는 `salaryAccountContent`가 없고 `onSaveSalaryAccount`도 넘기지 않으므로 MY에 계좌 카드가 표시되지 않음(`FarmDiscovery.tsx` 310행). 문서 7번의 "고용주 MY에는 이 서버 계좌 카드가 표시되지 않으므로"와 일치 |
| 고용주도 가입 시 선택 계좌 포함 가능 | 맞음 | 가입 화면의 계좌 선택은 역할과 관계없이 표시됨(`FarmSignup.tsx` 285~293행). 서버는 역할과 관계없이 `salaryAccount`가 있으면 검증·암호화 후 저장(`SignupService` 65~67행, 83~86행) |
| 조회 권한은 근로자 전용 | 맞음 | `SecurityConfig`의 `/api/me/salary-account`는 `hasRole("WORKER")`. 거절 시 `403`, `no-store`, `{"code":"WORKER_ROLE_REQUIRED",…}`(accessDeniedHandler의 salary-account 분기) |
| 통합 검증 항목 1: 가입 201·고용주 역할 | 소스와 일치 | `SignupApi` 23행 `HttpStatus.CREATED`. 응답 `SignupResponse(id, loginId, name, role, nationalityType)`에 계좌 필드 없음 |
| 통합 검증 항목 2: 암호화 저장 | 소스와 일치 | `accountCrypto.encrypt(member.getId(), bankCode, accountNumber)` 뒤 `MemberSalaryAccount` 저장. 회원 ID를 AAD로 쓰는 암호문 |
| 통합 검증 항목 3: 고용주 GET 403 | 소스와 일치 | 위 SecurityConfig 근거. "가입 시 저장 허용과 근로자 전용 조회 권한은 서로 다른 계약"이라는 설명도 소스와 맞음 |
| 실행 여부 표현 | 적절 | "이번 문서 수정에서는 테스트·DB·서버를 실행하지 않았으며, 아래 항목을 이미 통과한 검증으로 간주하지 않는다." 그 아래의 "사용자 수동 확인 기록"(2026-11-30)과 구분됨 |
| 실제 DB 보호 | 적절 | 격리된 Testcontainers만 사용하고, 실제 개발·운영 DB에 SQL을 실행하지 않으며, 원문 번호를 로그에 남기지 않도록 명시 |

**S-1 (문서 보완 제안, 경미):**
- 수정된 6번은 "계좌 체크 → 은행 선택 → 가상 번호·예금주명 입력"만 안내합니다.
- 그런데 가입 화면은 계좌를 포함하면 **1원 체험 인증**(`DemoAccountVerification`)을 완료해야 제출됩니다. 완료하지 않으면 "급여 수령 계좌의 1원 체험 인증을 완료해 주세요." 오류가 납니다(`FarmSignup.tsx` 95~97행, 319행).
- 문서 전체에 "1원"이라는 언급이 없어, 6번만 따라가면 가입 완료 단계에서 막힐 수 있습니다. 이 누락은 이번 수정 이전부터 있었지만, 이번에 수정한 줄에 해당합니다.
- 수정 제안: 6번에 "… 예금주명을 입력하고 1원 체험 인증을 완료한다"를 추가합니다.
- 참고: `DemoAccountVerification`은 실제 사용 중인 체험 UI이며 제거 대상이 아닙니다(이전 보존 조건).

**관찰 S-2 (화면, 문서 결함 아님):** 고용주로 가입할 때도 계좌 체크 문구가 "급여 수령 계좌도 함께 등록하기"로 표시됩니다(`FarmSignup.tsx` 288행). 다른 곳의 고용주용 문구는 "급여 지급 계좌"(`FarmSalaryAccountCard.tsx` 25행)입니다. 문서와는 상관없는 화면 문구 관찰입니다.

## 4. 링크와 공백

- `farm-app-history-api.md`: 상대 링크 2개(`verification/2026-12-01-farm-app-history/VERIFICATION_REPORT.md`, `…/f01-recheck/F01_RECHECK_REPORT.md`) 모두 존재합니다.
- `farm-signup-api.md`: 상대 링크 1개(`verification/2026-11-30-farm-signup/VERIFICATION_REPORT.md`) 존재합니다.
- 이번에 추가된 줄에는 링크가 없습니다.
- `git diff --check`: 종료 코드 0

## 5. O-2 변경 보존

다음 5개 파일의 SHA-256이 O-2 재검증 시작 전(`o2-recheck/before/hashes.txt`), 이번 확인 시작 전(`before/hashes.txt`), 확인 후에 모두 같습니다:
- `WorkChangeRecorder.java`
- `WorkChangeRecorderTest.java`
- `WorkChangeRecorderCompletionTest.java`
- `WorkerNotificationEventsTest.java`
- `backend-demo-removal.md`

`o2-recheck/` 폴더 안의 파일도 이번 확인 중 바뀌지 않았습니다.

## 6. Git 상태 (before/·after/)

| 항목 | 확인 전 | 확인 후 |
|---|---|---|
| 브랜치 | codex/farm-remove-backend-demo | 같음 |
| HEAD | ee767fe72777… | 같음 |
| 스테이징 | 0개 | 0개 |
| 인덱스 파일 해시 | dcb3f0e1279… | 같음 |
| 미커밋 수정 7개(O-2 5개 + P3 문서 2개), 미추적 `o2-recheck/` | 기록 | 같음 + 이 기록 폴더 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |

git add, 커밋, 푸시, 병합, 브랜치 변경, 의존성 설치는 하지 않았습니다.

## 7. 검증하지 않은 것

- 두 수동 절차의 실제 수행 결과: 화면 이동, 저장 성공, 버전 증가, 재확인 안내 표시
- 고용주 가입 계좌의 통합 검증 항목: 201, 암호화 저장, 고용주 GET 403의 실제 HTTP·DB 결과
- 공고 등록 화면의 세부 입력 제한(시각 단위·휴게 규칙 등)에 예시 값이 맞는지는 `WorkScheduleValidator`를 실행하지 않아 확인하지 않음
- 문서의 나머지 기존 내용 중 이번 변경과 무관한 부분

## 8. 생성한 파일

`farm-api/docs/verification/2026-12-05-backend-demo-removal/p3-doc-static/` 안:

- `STATIC_REPORT.md`
- `before/`: `git.txt`, `status.txt`, `status-full.txt`, `hashes.txt`
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`

모든 기록 파일의 줄 끝 공백과 마지막 빈 줄을 정리했습니다.
