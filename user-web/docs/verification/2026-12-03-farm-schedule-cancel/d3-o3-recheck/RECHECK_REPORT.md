# 날짜별 모집 취소 D-3·O-3 재검증 (2026-12-03)

판정: D-3와 O-3의 보고된 사례는 **해결**. 다만 D-3와 같은 종류의 새 결함 **D-4(낮음)** 를 찾았다.

- 폴더 `C:\Users\HCB\Desktop\wonday`, 브랜치 `codex/farm-schedule-cancel`
- HEAD `c9edb333db0d336284c943ee6f8f0c7e93198d04` (전후 동일), staged 0, Git index 해시 동일
- `user-web/src`와 기존 검증 기록: 전후 해시 동일. 바뀐 것은 hook·screen 테스트 2개뿐이다(`after/changed-files.txt`).
- 다른 worktree는 접근하지 않았다.

## 실행

`FARM_TEST_VITE_CACHE_DIR=<검증 전용 임시 폴더>` 로 user-web에서 실행했다. 끝난 뒤 임시 캐시를 지웠다.

```
node --test --test-concurrency=1 --test-reporter=spec tests/farm-schedule-cancellation-model.test.mjs tests/farm-schedule-cancellation-hook.test.mjs tests/farm-schedule-cancellation-screen.test.mjs tests/farm-schedule-cancellation-app.test.mjs
```

| 실행 | 결과 | exit | 로그 |
|---|---|---|---|
| 받은 그대로 4개 파일 | 232/232 | 0 | logs/run-1-as-received.log |
| 보강 뒤 4개 파일 | 254/258 | 1 | logs/run-2-final.log |

보강 뒤 파일별(따로 실행, `node --test --test-reporter=spec tests/<파일>`, logs/file-*.log):

| 파일 | 통과/전체 | exit |
|---|---|---|
| model | 33/33 | 0 |
| hook | 89/89 | 0 |
| screen | 91/95 (D-4 4건) | 1 |
| app | 41/41 | 0 |

`logs/authoring/`은 제 테스트 자료 실수 1건이 섞인 중간 실행이다. 판정에서 제외한다.

## D-3: 보고된 사례 해결

- 409 뒤 최신 조회가 확정 근무·시작·시작 시각 누락 → 버튼 잠금, 이유 표시, 진행 안내 없음.
- 이전 성공 → 재확인 409 → OPEN 조회 → 성공 유지, 잠금, 기존 결과 확인 안내. 다음 재확인도 최초 본문.
- 미확정 → OPEN 또는 확정 근무 조회 → 미확정·본문 유지, 같은 요청 재확인 안내.

## O-3: 해결

- 404·409 → 조회 성공(OPEN·REMOVED) → 해당 오류만 정리, 자동 POST와 성공 영수증 없음.
- 404·409 → 조회 실패(500·404·통신 오류) → 기존 거절 유지.
- 이전 성공이 있으면 성공·최초 본문 유지. 미확정이면 오류·미확정·본문 유지(전송 전 404·409 포함).
- 400·403·415는 정리 대상이 아니다.

## 기존 보호 동작

받은 4개 파일의 기존 검사(CSRF, 조건 버전, 동일 재요청, 이전 성공, 미확정, 계정·역할·로그아웃 숨김, 늦은 응답 차단, 진행 중 POST 유지, 이탈 중단, 창 소유권·초점, D-1·D-2)는 모두 통과했다.

## 결함 D-4 (낮음): 최신 조회 안내가 공고 재조회 뒤에도 남아 버튼과 어긋난다

1. 409 → "최신 모집 상태 확인" → OPEN → "모집 취소가 가능한 상태예요" 표시.
2. 공고 재조회 결과가 확정 근무·시작·모집 취소로 바뀐다.
3. 실제: 버튼은 잠기고 이유도 나오지만 "모집 취소가 가능한 상태예요"가 함께 남는다.

반대로 "확정 근무가 남아 … 취소할 수 없어요" 뒤 확정이 사라지면, 버튼은 열리는데 그 문구가 남는다.

- 기대: 버튼과 안내가 같은 최신 상태를 따른다.
- 원인: `FarmScheduleCancellationPanel.tsx`의 `load()`가 안내를 문자열 `notice`로 저장한다. 버튼은 새 `snapshot`으로 다시 판정하지만, 재조회 때 `notice`는 지우거나 다시 계산하지 않는다.
- 영향: 화면 문구만 모순된다. 잘못된 POST는 나가지 않는다.
- 재현: screen "D-3·O-3 재검증 보강" 마지막 4건. 받은 구현에서 실패하는 상태로 남겼다.
- 참고: 성공·오류 때의 안내 유지는 필요하므로, 재조회 뒤 달라진 상태에 맞춰 다시 판정하면 된다.

## 관찰

- 새로 추가된 관찰은 없다. 이전 O-1·O-2는 이번 대상이 아니다.

## 추가한 테스트와 이유

- 기존 기대값은 바꾸지 않았다. 받은 4개 테스트와 support 사본은 `before/*.txt`.
- screen 19개: 안내의 이유 문구, 조회 실패·REMOVED·OPEN의 404/409 양쪽, 안내 뒤 재조회를 보는 검사가 없었다.
- hook 7개: 이전 성공·미확정·다른 거절이 정리되지 않는지 보는 검사가 없었다.

## 검증하지 않은 범위

실제 브라우저, 실제 서버·DB·보안 필터, 통합·E2E·전체 테스트, 지정한 4개 외 테스트.
