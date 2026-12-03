# CHANGE-04 D-1~D-3 재검증: 관찰 사항

- 작성: 검증자(Claude), 2026-12-02

## O-1 D-1·D-2·D-3 수정 동작 확인 요약

- D-1: 본문 없는 PUT 403 뒤 `/me`를 확인한다. 같은 고용주이면 상세·입력창·작성 내용을 유지한다.
  - 저장 버튼은 '최신 기록과 비교' 전까지 비활성이다. 비교 뒤 새 CSRF로 같은 본문을 명시적으로 저장한다.
  - 다음 경우에는 이전 결과·본문·개인정보를 숨긴다: 역할 거절 JSON 403(같은 고용주 `/me`여도), 다른 고용주, 로그아웃, 같은 ID 근로자 역할.
  - 후속 `/me` 500은 계정 변경으로 보지 않는다.
- D-2: 상세 재조회 대기·일시 500에서 같은 패널 DOM을 유지하고 개인정보·선정 영역은 숨긴다.
  - 재확인 PUT과 상세 GET은 완료 순서와 관계없이 유지된다(regressions D-2).
  - 실제 상세 이탈과 상세 401(세션 변경)에서는 PUT이 중단되고 늦은 응답은 표시되지 않는다.
- D-3: 같은 ID가 근로자가 되면 근로자 GET의 현재 기록(버전 3)만 표시한다. 이전 고용주의 성공·입력·안내·미확정은 표시하지 않는다.
  - 고용주로 돌아오면 새 GET 전에는 숨기고, 새 GET 뒤 이전 성공을 복구한다.

## O-2 소비되지 않은 포커스 예약이 남는다

- 저장 성공 때 포커스가 패널 안에 있으면 `requestFocus(key)`를 예약한다.
- 패널이 다시 마운트되지 않으므로 예약이 소비되지 않고 남는다(T-1 원인).
- 나중에 같은 키의 패널이 처음 `verified`로 바뀌고 그때 포커스가 body이면 패널로 포커스가 이동할 수 있다. 사용자가 옮긴 포커스를 빼앗지는 않는다(body일 때만).

## O-3 검증자 기존 화면 테스트 1건의 원장 키 형식 갱신

- `farm-change-reason-screen.test.mjs`의 "PUT 전송 중 패널 언마운트(상세 이탈)"는 원장을 `memberId:assignmentId` 키로 직접 읽었다. D-3에서 키가 `memberId:role:assignmentId`로 바뀌어 항목을 찾지 못해 기준선에서 실패했다(TypeError).
- 키 문자열만 `${EMPLOYER.id}:EMPLOYER:${ASSIGNMENT}`로 갱신했다. 기대값(미확정 유지·마지막 성공 없음)은 그대로이며 갱신 뒤 20/20 통과했다.

## O-4 수정 전 기록 보존

- 기존 DEFECTS.md, defects-output.txt, final-run-script.sh(옛 defects 파일명 포함) 등 상위 폴더 기록 38개는 이번 작업 전후 해시가 같다(prior-records-hashes-*).
- 상위 폴더에는 이전 이관 세션의 VERIFICATION_REPORT.md·preserve-after.txt가 없다. 이번 작업 범위가 아니므로 만들지 않았다.

## O-5 모의 HTTP·jsdom 한계

- 모든 HTTP는 모의 fetch다. 실제 서버의 CSRF 거절(본문 없는 403), 역할 거절 JSON, Security 체인은 실행하지 않았다.
- React 위치 유지, 포커스, blur·pagehide·visibilitychange, inert는 jsdom 결과이며 실제 브라우저 결과가 아니다.
