# 농업 QA 일괄 수정 재검증 보고서

- 시작: 2026-12-08 10:51:30 KST
- 검증 종료: 2026-12-08 11:22:25 KST
- 보고서 작성 완료: 2026-12-08 11:22:25 KST
- 총 소요: 30분 55초

## 1. 결론

**재검증 불통과.**

| 영역 | 결과 |
|---|---|
| Java 컴파일 | 통과 |
| 이력서 API 영향 단위 테스트 | 통과 (88/88) |
| user-web lint·build | 통과 |
| user-web 테스트 | 실패 |

이번 QA 변경이 만든 회귀는 3가지입니다. 모두 HEAD 기준 사본에서는 통과하고 현재 코드에서만 실패하며, 원인 위치까지 재현했습니다.

| ID | 결함 | 실패 테스트 | 심각도 |
|---|---|---|---|
| D1 | 지원자 조회 공통 훅에 `window` `blur` 숨김을 추가해, Alt+Tab·다른 창 클릭만으로 목록·상세가 사라지고 **이미 보낸 선정 POST가 중단됨** | 9건 | 높음 |
| D2 | 이력서·맞춤설정 "입력창 닫기"에서 키보드 초점 복원이 사라짐(초점이 body로 이동, 기존 회귀 R-3 재발) | 3건 | 중간 |
| D3 | 맞춤 일자리 목록에서 연 "관심 조건 설정"의 뒤로가기가 원래 목록이 아니라 MY로 이동 | 1건 | 중간 |

- 나머지 실패 13건은 결함이 아닙니다.
  - 9건: 이번 수정의 의도된 사양 변경(시·분 표시, 닫기 시 초안 폐기, 안내 축소, 중복 제거)에 맞춰 기존 기대값이 갱신되지 않은 **테스트 가정 오류**입니다.
  - 4건: 의도는 맞아 보이나 동작이 바뀌어 **작성자 확인이 필요한 항목**입니다.
- 전체 실행에서 파일 단위로 중단된 26개는 **환경(자원 고갈) 영향**입니다.
  - D2·D3 실패가 단언 출력 중 메모리를 크게 써서 다른 테스트 프로세스까지 연쇄로 중단됐습니다.
  - 26개 중 25개는 단독 실행에서 전부 통과합니다. 나머지 `farm-recruitment-close-app`의 실패 2건은 D1에 포함됩니다.

## 2. 경로·기준·검증 대상

### 경로와 기준
- 저장소 `C:\Users\HCB\Desktop\wonday`, 브랜치 `main`, HEAD `30705ad039e9e85ee1f07746a97e94a05164337e`로 요청과 같습니다.
- 시작 시 읽기 전용으로만 확인했습니다. pull·fetch·checkout·reset·clean·stash는 실행하지 않았습니다.

### 변경 37개 파일 (`static/changed-files.txt`)
- 37개 모두 현재 파일 SHA-256이 `changes.json`의 after 값 및 `staged/` 사본과 같습니다.
- git 변경 목록(문서 제외)과 `changes.json` 목록이 정확히 일치합니다. 누락·초과는 0개입니다.
- 기존 파일 28개는 `original/` 사본이 HEAD 블롭과 정규화 해시로 같습니다.
  - 원본은 CRLF, 수정본은 LF입니다. `core.autocrlf=true`라 git diff에는 내용 변경만 나타납니다.

### 변경 내역 폴더
- `farm-qa-fixes-2026-12-08` 안의 75개 파일 해시는 검증 전후로 같습니다.
- `apply_changes.py`는 실행하지 않았습니다.

### 이미 수행된 확인
noEmit·ESLint·구문 검사·diff --check 기록은 이번 결과로 재사용하지 않았습니다. 이번에 직접 실행한 결과만 아래에 기록합니다.

## 3. 실행 명령·종료 코드·소요 (`logs/timing.txt`)

| # | 위치 | 명령 | 종료 코드 | 소요 |
|---|---|---|---|---|
| 1 | farm-api | `gradlew.bat --offline --no-daemon compileJava compileTestJava` | 0 | 110초 |
| 2 | farm-api | `gradlew.bat --offline --no-daemon unitTest --tests` (7개 클래스) | 0 | 23초 |
| 3 | user-web | `node --test` 선별 78개 파일 (`static/selected-web-tests.txt`) | 1 | 162초 |
| 4 | user-web | `npm test` (`node --test tests/*.test.mjs`) | 1 | 467초 |
| 5 | user-web | `npm run lint` (`eslint .`) | 0 | 156초 |
| 6 | user-web | `npm run build` (`tsc -b && vite build`) | 0 | 49초 |

원인 분리용 보조 실행 로그는 다음 위치에 있습니다.
- `logs/web-serial/`, `logs/full-serial/`: 단독 재실행
- `logs/baseline-head/`: HEAD 기준 사본
- `logs/isolation-blur/`: `blur` 한 줄 제거 실험

## 4. Java 컴파일·영향 단위 테스트

### 태스크 확인
- `unitTest`는 `excludeTags integration, known-defect`이고 Spring context를 띄우지 않습니다.
- 선택한 7개 클래스 모두 `@Tag`, `SpringBootTest`, Testcontainers를 쓰지 않습니다.
- DB·Docker는 사용하지 않았습니다.

### 결과 (`java/summary.txt`, XML 8개)
88건 통과, 실패·오류·건너뜀 0입니다.

| 클래스 | 건수 |
|---|---|
| `WorkApplicantResumeServiceTest` | 7 |
| `WorkApplicantResumeApiTest` | 4 |
| `WorkApplicantApiTest` (중첩 포함) | 22 |
| `PostingApplicantGroupApiTest` | 7 |
| `JobPostingOptionsSecurityDeclarationTest` | 2 |
| `ResumeApiTest` (근로자 본인 이력서) | 25 |
| `ResumeServiceTest` | 21 |

### 이력서 API 정적·단위 확인

| 항목 | 판정 | 근거 |
|---|---|---|
| 본인 공고·날짜 소속·현재 회차 | 통과 | `WorkApplicantQueryService.detail()` 재사용: 고용주 역할 → 소유 공고 → 소유 일정 → `findCurrentOwned`. 서비스 테스트 3건 |
| 근로자 역할·다른 고용주 거절 | 통과 | API에서 principal null·WORKER면 `AccessDeniedException`, 서비스 조회 없음. `detail()` 거절 시 저장소 미조회. 테스트 |
| 조회 불가 상태에서 저장소 미조회 | 통과 | `canViewContact`(현재 회차이면서 PENDING/SELECTED)가 false면 `RESUME_ACCESS_DENIED`(403), `verifyNoInteractions(resumes)` |
| 등록·미등록 구분 | 통과 | 미등록은 `registered=false`, 빈 문자열, version 0, `updatedAt` null. 테스트 |
| `Cache-Control: no-store` | 통과 | 정상 응답 단위 테스트. 오류 응답은 `WorkApplicantErrorHandler`가 `noStore()`로 응답(코드 확인) |
| 현재 이력서(스냅샷 아님) | 확인 | `WorkerResumeRepository.findById(workerId)`로 최신 이력서를 읽습니다. 화면에도 "지원 당시 스냅샷 아님" 문구 |
| SecurityConfig | 확인(정적) | `GET /api/job-postings/*/schedules/*/applications/*/resume` → `hasRole("EMPLOYER")`. 앞선 규칙 중 이 경로를 넓게 허용하는 것은 없고 마지막은 `denyAll` |
| 기존 근로자 본인 이력서 API | 유지 | `/api/me/resume` GET·PUT `hasRole("WORKER")` 규칙이 바뀌지 않음. `ResumeApiTest` 25건 통과 |
| 예외 처리 | 확인(정적) | `WorkApplicantErrorHandler`의 대상에 새 API를 추가. 403 `EMPLOYER_ROLE_REQUIRED`, 503, 500 모두 `no-store` |

### 미검증
- 새 엔드포인트의 MockMvc HTTP 수준 테스트(상태 코드·오류 본문 매핑)가 없습니다.
- SecurityConfig 선언 순서를 검사하는 테스트에도 새 경로가 포함돼 있지 않습니다.
- 실제 보안 필터 체인 401/403과 DB 기반 동작은 통합 테스트 금지 범위라 실행하지 않았습니다.

## 5. user-web 선별 테스트

### 실행
- 변경 모듈을 import하는 테스트와 관련 도메인 테스트 78개 파일을 선별했습니다.
- 결과: 3,985건 중 통과 3,958건, 실패 27건, 취소·건너뜀 0입니다.

### 원인 분리 방법
- **기준 비교:** 스크래치패드에 HEAD 기준 사본(`original/` 반영, 새 파일 제거, `shared/`·`farm-api` reference 폴더 포함)을 만들었습니다. 실패한 23개 파일이 모두 HEAD에서 통과합니다(`logs/baseline-head/summary.txt`).
- **단독 재실행:** 파일 단위 중단 4개는 현재 코드로 단독 실행 시 모두 통과합니다(`farm-work-group-update-model·hook·screen`, `farm-work-cancel-all-app`). 따라서 환경(자원) 문제입니다.
- **저장소 보호:** 실제 저장소의 코드·테스트는 수정하지 않았습니다. 진단은 모두 스크래치 사본에서만 했습니다(`analysis/diagnostics.txt`).

### 결함 D1 — `useFarmApplicants.ts` 21행(`useApplicantResource`)의 `window.addEventListener("blur",hide)`

- **원인:** 지원자 목록·상세·연락처·이력서가 모두 쓰는 공통 훅에 `blur` 숨김이 추가됐습니다.
  - 창만 바꿔도(Alt+Tab, 다른 창 클릭) 목록과 상세를 지웁니다.
  - `focus` 때 다시 조회합니다.
  - 상세가 사라지면서 진행 중인 하위 요청까지 중단됩니다.
- **원래 사양(HEAD 테스트):** `blur`만으로는 전체 연락처만 숨기고, 목록·상세와 진행 중 요청은 유지합니다. `focus`만으로는 다시 조회하지 않습니다.
- **재현:** 현재 코드에서 아래 9건이 실패합니다.
  - `farm-applicants-screen` 340·385·428·559
  - `farm-early-end-screen` 442
  - `farm-work-cancellation-screen` 385
  - `farm-change-reason-d1-d3-recheck` 264
  - `farm-recruitment-close-app` 217·236
- **격리 실험:** 스크래치 사본에서 이 리스너 두 줄만 제거하면 5개 파일 211건이 전부 통과합니다(`logs/isolation-blur/`).
- **영향:**
  - "선정 POST 진행 중 창 blur만으로 선정 요청이 중단되지 않음"이 실패합니다. 다른 창을 클릭하기만 해도 이미 보낸 선정 요청이 중단돼 결과가 미확정 상태가 됩니다.
  - 이는 요청 사양의 "전송 중·결과 미확정 요청 보존"과 "창 전환 시 미저장 초안을 버리지 않음"에 어긋납니다.
  - 목록을 불필요하게 다시 조회하고, 보던 상세 위치를 잃습니다.
- **수정안:**
  - 공통 훅에서 `blur` 숨김을 제거합니다.
  - 전체 연락처와 새 이력서 패널(`FarmApplicantResume`)에만 기존 연락처 방식의 `blur` 숨김을 적용합니다.
  - 복귀 후 다시 보려면 명시적으로 클릭하게 합니다.
  - 선정·조기 종료·취소 등 진행 중 요청의 abort를 상세 표시 여부와 분리합니다.
- **재검증 범위:** 위 5개 파일, 신규 이력서 패널 테스트, `npm test`

### 결함 D2 — 키보드 닫기 초점 복원 회귀

- **위치:**
  - `FarmServerResume.tsx`: `dismiss()`가 `transition.current=null`로 둡니다. 기존 코드는 닫기 버튼에 초점이 있을 때 `{button, editing:false}`로 복원 대상을 설정했습니다.
  - `FarmServerPreferences.tsx`: 기존 `arm(e.currentTarget)`이 빠졌습니다.
- **재현(스크래치 진단):** 키보드로 "입력창 닫기"를 누른 뒤 `document.activeElement`가 `BODY`입니다. 기대값은 "이력서 수정" 버튼입니다.
- **실패 테스트:**
  - `farm-resume-screen` 34 [회귀 R-3]
  - `farm-resume-app` 69 [회귀 R-3]
  - `farm-preferences-screen` 78
- **메모리 고갈과의 관계:** DOM 노드 단언이 실패하면서 assert가 노드를 출력하는 동안 32~108초 동안 메모리를 소진했습니다(`Array buffer allocation failed`). 이것이 전체·선별 실행의 연쇄 파일 중단을 유발했습니다.
- **수정안:** `dismiss()`에서 키보드 호출일 때 기존 초점 복원 대상을 설정합니다. 폐기 확인 후 닫힐 때도 같은 처리를 합니다.

### 결함 D3 — 맞춤 일자리에서 연 관심 조건 설정의 뒤로가기

- **위치:** `App.tsx`의 `goFarmBack()`이 먼저 `farm:back` 이벤트를 보냅니다.
  - `FarmServerPreferences`의 `useFarmBackAction(dismiss)`가 처리하며 `onClose`가 `setFarmProfilePage("지원한 일자리")`로 이동합니다.
  - 그 결과 기존의 원래 화면 복귀 로직(`farmProfileReturnToSource`)이 실행되지 않습니다.
- **재현(스크래치 진단):** 뒤로가기 후에도 `.farm-profile`이 남아 있고, 맞춤 목록이 없으며, 제목이 "지원한 일자리"입니다.
- **실패 테스트:** `farm-preferences-app` 118
- **수정안:** 편집기 닫기 핸들러가 원래 화면 복귀 여부를 존중하도록 합니다.
  - 예: `onClose`에서 `farmProfileReturnToSource`이면 원래 탭으로 복귀
  - 또는 편집기 back 처리 뒤 App 복귀 로직을 이어서 실행
- **추가 확인 권장:** 이력서·급여 계좌도 다른 탭에서 진입한 경우 같은 문제가 있는지 확인해야 합니다.

### 테스트 가정 오류 — 의도된 사양 변경에 맞춰 기대값 갱신이 필요한 9건

| 테스트 | 기존 기대 | 현재(의도된 변경) |
|---|---|---|
| `farm-schedule-update-screen` 123 ×4 | "시작 일시: … 09:00:00" | 시·분 표시 |
| `farm-schedule-update-app` 86 | 시작 시각 입력값 `22:00:00` | `22:00` (시·분 입력) |
| `farm-schedule-update-screen` 133 | 닫아도 초안 보관 | 명시적 닫기 = 폐기 확인 후 저장값 복귀 |
| `farm-favorites-screen` 71 | "창으로 돌아오면 찜 상태를 자동 확인" | 자동 확인 안내 축소(제거) |
| `farm-home-tabs-screen` 132 | "창으로 돌아오면 로그인 상태를 자동 확인" | 같은 축소 |
| `farm-schedule-cancellation-screen` 70 | 별도 "확정 근무 0명" | 정보 정렬·중복 제거로 "지원 현황 … 확정 0명"에 통합 |

이 9건은 첫 실패 단언 이후의 단언(개인정보 숨김, 버튼 잠금 등)이 실행되지 않았습니다. 기대값 갱신 후 재확인해야 합니다.

### 작성자 확인 필요 — 4건

- **`farm-preferences-screen` 66 "저장 중 닫으면 중단·미확정":**
  - 새 `dismiss()`는 전송 중이면 `actions.cancel()`을 호출하지 않습니다. 그래서 요청이 계속 진행되고, 닫은 뒤 늦은 성공이 반영되며, "미확정" 안내가 나타나지 않습니다.
  - "전송 중 요청 보존" 의도와는 맞습니다. 하지만 사용자는 닫기를 취소로 오해할 수 있습니다.
  - 이력서 닫기도 같은 방식으로 바뀌었습니다.
- **`farm-schedule-update-screen` 213 ×3:**
  - 근무일만 바꾸고 시작 시각은 편집하지 않았을 때 요청이 `plannedStartAt: "2026-12-22T08:00:00"`(기존 초 보존)입니다. 편집한 종료·휴게는 `"…T17:00"`입니다.
  - 이번 배치에서 수정된 이 테스트는 `…T08:00`을 기대합니다.
  - README의 "편집하지 않은 정밀 시각 보존"과 테스트 기대가 서로 다르므로, 어느 쪽이 사양인지 결정이 필요합니다. 한 요청 안에서 초 표기가 섞이는 점도 함께 판단해야 합니다.

## 6. user-web 전체 검증

| 검사 | 결과 |
|---|---|
| `npm test` | exit 1. 집계 5,754건, 통과 5,703, 실패 51, 취소·건너뜀 0 |
| `npm run lint` | exit 0, 메시지 없음 |
| `npm run build` | exit 0, 267 modules. 기존 500kB 초과 chunk 경고만 있음 |

전체 테스트 실패 51건의 구성은 다음과 같습니다.
- **선별 실행과 같은 테스트 수준 실패:** 위 23건 중 22건(`farm-recruitment-close-app` 236은 전체 실행에서 파일 중단에 포함)
- **새로 드러난 테스트 수준 실패 2건:** `farm-change-reason-d1-d3-recheck` 264, `farm-recruitment-close-app` 217 → 모두 D1
- **파일 단위 중단 26개:** 단독 재실행에서 25개 파일이 실패 0으로 통과했습니다(`logs/full-serial/summary.txt`). `farm-recruitment-close-app`은 실패 2건(217, 236)으로 D1입니다.
- **집계 건수:** 파일 중단 때문에 5,754건은 실제 전체 테스트 수보다 적게 집계됐습니다. 같은 전체 검증은 반복하지 않았습니다.

## 7. 요청 항목별 판정

| 영역 | 항목 | 판정 |
|---|---|---|
| 탐색 | 묶음→날짜 상세→뒤로 / 날짜 목록→상세→뒤로 / 내부 뒤로 1회에 한 화면 | 단위(`farm-qa-navigation` 2건 통과), 화면 통합 테스트 없음 → 부분 확인 |
| 탐색 | 고용주 목록 위치·조건 복원, MY 복귀, 이전 상세 패널 제거 | 테스트 없음(정적 확인만). 스크롤 기억은 회원별 키 |
| 탐색 | 최근 본 공고 계정 분리 | 정적 확인: `lastEmployerPosting.memberId===farmMember.id`. 테스트 없음 |
| 탐색 | 맞춤설정 뒤로가기 | **D3 실패** |
| 편집 | 미저장 변경 폐기 확인(취소 시 유지, 승인 시 저장값) / 변경 없으면 확인 없음 | `confirmFarmDiscard` 단위 테스트 통과. 일정·작업군 화면 테스트 일부 통과. 이력서·맞춤설정은 D2 관련 실패로 일부 미실행 |
| 편집 | 전송 중·미확정 요청 보존 | 일정·작업군 hook 테스트 통과. **D1로 선정 POST가 blur에 중단됨**. 맞춤설정 닫기 동작은 확인 필요 |
| 창 전환 | 이벤트 처리 방식 | `blur`·`focus`·`visibilitychange`·`pagehide`·`pageshow` 이벤트를 쓰며 Alt+Tab 키 자체를 가로채지 않습니다(정적). 공통 훅의 `blur` 적용 범위가 결함(D1) |
| 창 전환 | 초안 유지·다른 계정 차단·늦은 응답 무시 | 기존 hook·app 테스트 다수 통과. 지원자 화면은 D1로 실패 |
| 개인정보 | 연락처 창 이탈 숨김·복귀 재확인 | 연락처 숨김 테스트 통과. 다만 목록·상세까지 지우는 과잉 동작(D1) |
| 개인정보 | 이력서 숨김·명시적 조회·다른 지원자 전환 | 테스트 없음. 정적 확인 결과는 아래와 같습니다 |
| 검색 | `q` 전달·범위 | `normalizeServerSearch`가 소문자화·중복 제거·10단어·100자 제한 뒤 `q` 파라미터를 보냅니다. 백엔드는 제목·작업 내용(description)·작업지(workLocation)를 단어별 AND로 검색하며, 고용주명 검색은 없습니다. UI 문구와 일치합니다. 검색 화면·API·모델 테스트 통과 |
| 표시 | 시·분 입력, 정밀 시각 보존 | 테스트 가정 오류 6건, 확인 필요 3건(5절) |
| 표시 | 완료·선정 버튼 구분, 모집 취소 정렬 | 화면 테스트 대부분 통과. 취소 확인창 1건은 테스트 가정 오류 |
| 표시 | 자동 확인 안내 축소 후 로딩·오류 유지 | 안내 제거는 의도대로. 로딩 문구 분기는 코드상 유지(테스트 2건은 기대값 갱신 필요) |

이력서 관련 정적 확인:
- 상세 컴포넌트가 지원자별 `key`로 다시 마운트되므로, 다른 지원자로 바꾸면 열린 상태와 자료가 초기화됩니다.
- 이력서는 "이력서 보기"를 눌렀을 때만 조회합니다(`enabled=opened`).
- **확인 필요:** 창에서 벗어났다 돌아오면 `focus`가 다시 조회를 실행합니다. `opened`가 유지되므로 다시 클릭하지 않아도 이력서를 재요청합니다. 연락처는 다시 클릭해야 보이는 기존 방식과 다릅니다.

## 8. 미검증 범위

- Java 통합 테스트, 실제 보안 필터 체인과 DB, fullTest·ciIntegrationTest는 금지 범위라 실행하지 않았습니다. JaCoCo 재측정과 게이트도 요구되지 않아 실행하지 않았습니다.
- 다음 신규 코드에는 테스트가 없습니다.
  - `FarmApplicantResume`·`farmApplicantResumeApi`·`useFarmScrollMemory`
  - 최근 본 공고 계정 분리
  - 고용주 목록 위치 복원
  - 새 Java 엔드포인트의 HTTP 수준 테스트
- 테스트 가정 오류와 확인 필요 항목의 테스트는 첫 실패 지점 뒤의 단언이 실행되지 않았습니다.
- 실제 브라우저의 Alt+Tab·최소화 동작은 확인하지 않았습니다(DOM 이벤트 모의만 사용).

## 9. 커버리지 임시 정책

- 로컬 `.github/workflows`와 `farm-ci.gradle`의 게이트 설정은 변경·동기화하지 않았습니다. 해당 경로는 git 상태에서 변경 없음입니다.
- 커버리지 비활성화는 결함으로 보고하지 않습니다.

## 10. 전후 상태

`before/`·`after/`에 기록했습니다.
- **git 상태:** 이 검증 폴더 제외 62,262줄이 같습니다.
- **diff:** 전체 diff SHA-256이 같습니다.
- **변경 파일:** 37개 해시가 모두 같습니다.
- **QA 원본 폴더:** 75개 파일 해시가 모두 같습니다.
- **빌드 산출물:** `user-web/dist`와 `farm-api/build`가 다시 생성됐습니다(둘 다 git 무시 대상).
- **스크래치 사본:** 스크래치패드에만 있습니다. `node_modules` 연결(junction)은 링크만 제거했고, 원본 `node_modules`가 남아 있음을 확인했습니다.
- **수정하지 않은 것:** 코드 수정, 원본 복원, 커밋·푸시, Docker·서버 실행, 실제 DB 접속은 하지 않았습니다.
- **잔여 프로세스:** 이번 검증이 띄운 node·java 프로세스는 남아 있지 않습니다.
- **보고서 내용:** 비밀키·환경변수·연락처 원문을 포함하지 않았습니다. 테스트의 가상 데이터만 인용했습니다.
