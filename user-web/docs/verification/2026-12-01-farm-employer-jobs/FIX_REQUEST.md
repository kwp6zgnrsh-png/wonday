# FIX_REQUEST — 고용주 내 공고 API 연결

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: codex/farm-employer-jobs, HEAD f98572d + 미커밋 구현
운영 코드는 수정하지 않았다.

## F01. 기존 공고의 time_zone NULL 하나로 고용주 내 공고 전체가 형식 오류가 됨

### 심각도

중간. 해당 고용주의 홈·내 공고·상세·MY 집계를 모두 볼 수 없다. 데이터 손상은 없다.

### 근거

| 위치 | 내용 |
|---|---|
| `farm-api/src/main/resources/db/migration/V4__add_job_time_zone_and_schedule_version.sql` | `ALTER TABLE job_posting ADD COLUMN time_zone VARCHAR(64) NULL;` V4 이전 공고는 NULL일 수 있다. |
| `farm-api/.../job/entity/JobPosting.java` | `@Column(name = "time_zone", length = 64)`, nullable |
| `farm-api/.../JobPostingQueryServiceTest#legacyPostingWithNullTimeZoneKeepsNull` | 서버가 NULL을 GMT+9 등으로 채우지 않고 null로 응답하는 것을 기존 계약으로 보호한다. |
| `farm-api/.../JobPostingQueryService#recruiting` | null·빈 시간대는 모집 중이 아닌 것으로 처리한다. 서버는 이런 공고를 정상 응답한다. |
| `user-web/src/farmEmployerJobApi.ts`의 `posting()` | `!text(v.timeZone)`이면 `invalid()`를 호출한다. 공고 하나라도 timeZone이 null이면 응답 전체가 "내 공고 응답을 확인할 수 없어요"로 거절된다. |

설명 문서(`user-web/docs/farm-employer-jobs-api.md`)의 정책도 같은 방향이다. "잘못된 시간대·누락된 시작 시각…은 모집 중으로 추정하지 않는다"는 표시하되 모집 중이 아닌 것으로 다루라는 뜻이며, 목록 전체를 거절한다는 뜻이 아니다.

### 재현 테스트

`user-web/tests/farm-employer-api.test.mjs`의 describe "결함 재현(FIX_REQUEST F01)" 아래 테스트 "기존 공고의 timeZone null이 있어도 내 공고 목록을 읽을 수 있어야 함"이다.

- 수정 전까지 실패 상태를 기록하려고 node:test `todo`로 실행한다. 실행 결과의 `todo 1`이 이 테스트다.
- 현재 실패 메시지: `FarmEmployerJobError: 내 공고 응답을 확인할 수 없어요. 다시 조회해 주세요.`
- 단독 실행 명령:

```powershell
cd C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday\user-web
node --test tests/farm-employer-api.test.mjs
```

### 기대 동작

- `timeZone: null`인 공고도 목록에 포함한다. 이 공고는 모든 날짜가 모집 중이 아니다(서버 `recruiting=false`).
- 상세의 시간대 표시는 "(시간대 확인 필요)"처럼 null을 그대로 노출하지 않는 안내가 적절하다. 현재 상세는 `({posting.timeZone})`을 그대로 출력한다.
- 그 밖의 관계 검증(집계·모집 여부·중복 ID)은 유지한다.

### 수정 제안(참고)

- `EmployerPosting.timeZone`을 `string | null`로 바꾸고, `posting()`에서 `nullableText(v.timeZone)`으로 검증한다.
- `FarmEmployerPostingDetail`의 시간대 표시는 null일 때 대체 문구를 쓴다.
- 수정 후 위 테스트의 `todo` 옵션을 제거해 일반 테스트로 고정한다. 기대값은 바꾸지 않는다.

### 범위 밖

근로자 공고 API(`farmJobApi.ts`)도 timeZone을 문자열로 요구한다. 근로자 목록은 공개 모집 공고만 다루므로 이번 결함 범위에 넣지 않았으며, 근로자 경로는 확인하지 않았다.
