# PR #131 P1·P2 재검증 (2026-12-03)

## 결론
- P1 통합: 이상 없음(아래 범위).
- P2: 요청한 통신 실패·503·버전 충돌 순서 해결. 단, "오래된 취소 가능 안내 정리" 기준은 한 경우에 어긋난다(P2-2, 낮음).

## 실행
위치 user-web. FARM_TEST_VITE_CACHE_DIR=이 폴더 .vite-cache-tmp(절대 경로, 종료 후 삭제), FARM_TEST_VITE_CONFIG_LOADER=runner(main 통합으로 기본 지원됨, 임시 로더 불필요).

    node --test tests/farm-schedule-cancellation-screen.test.mjs
    node --test tests/farm-schedule-cancellation-app.test.mjs
    node --test tests/farm-job-server-search-app.test.mjs
    node --test tests/farm-employer-app.test.mjs

| 파일 | received | final-1 | final-2 |
|---|---|---|---|
| schedule-cancellation-screen | 174/174 | 192/193 | 192/193 |
| schedule-cancellation-app | 64/64 | 76/76 | 76/76 |
| job-server-search-app | 39/39 | 39/39 | 39/39 |
| employer-app | 18/18 | 18/18 | 18/18 |

(통과/전체) 실패 1개는 [재현 P2-2]. skip·todo 0. 실행 간 건수는 더하지 않는다. 추가 실행한 테스트 파일 없음.
타입 검사(tsc noEmit), ESLint(App·FarmEmployerPostingDetail·FarmScheduleCancellationPanel), 두 테스트 node --check 통과.
authoring 로그: 검증자 검사 1개가 서버 거절 문구를 차단 안내로 잘못 보았고, 확인용 출력의 문법 오류도 있었다. 둘 다 고쳤고 PROBE는 삭제했다. authoring 로그는 재실행으로 일부 덮였다.

## P1 확인
- 두 패널 공존, 지역 조회→선택→확인→저장, 모집 취소 조회→확인창→확정 연결.
- 한쪽 쓰기 중 다른 쪽 잠금, 끝나면 해제. 공고 재조회·확인창 닫기가 진행 중 요청을 끊지 않음.
- 어느 쪽을 먼저 준비해도 확인창 하나. 닫으면 다른 쪽도 열림.
- 같은 고용주 세션 복원, 두 쪽 각각의 401 뒤 로그인 확인으로 복구. 자동 쓰기 없음.
- 다른 고용주·같은 ID 근로자·로그아웃: 두 기능 기록 숨김.
- 충돌 마커 없음(git grep). 인증 복원 호출과 의존성 배열, props·타입·오류 합산·busy 확인.

## P2 확인
- 통신 실패·503·HTML 200·버전 충돌·확정자 거절: 대기 중과 실패 뒤 차단·버튼 잠금 유지, 최초 본문 동일, 자동 전송 없음.
- 직접 조회·부모 재조회에서 0명 확인 시 차단 해제. 다른 미확정이 있으면 버튼 잠금은 유지.
- 조회 실패·다시 확정자면 차단 유지. 반복 실패에도 유지. 이미 시작 차단도 유지.
- 계정 변경 시 중단·숨김, 늦은 거절 무시, 같은 고용주 복구 뒤 미확정 유지.

## 결함 P2-2 (낮음)
재현: 최초 POST 미확정 → 최신 조회 확정자 1명 → 부모 재조회 성공 0명(차단 해제) → 같은 요청 재확인 → 409 버전 충돌.
결과: 대기 중 "아직 모집 취소 상태가 아니에요…"가 남고, 충돌 뒤 "모집 취소가 가능한 상태예요" 안내가 나온다.
원인: FarmScheduleCancellationPanel.tsx retry가 observation.latest의 차단 여부만 본다. 부모 자료로 이미 대체된 옛 observation도 남고, notice는 observation이 있기만 하면 부모 자료로 안내를 만든다.
영향: 안내가 잘못될 뿐, 새 취소는 최신 조회와 확인창을 다시 거친다. 수정 전 코드(setObservation(null))에서는 이 안내가 지워지는 구조였다(코드로 판단, 실행 비교하지 않음).
제안: observation이 현재 부모 자료 기준(source 일치)일 때만 유지하고, 아니면 지운다.

## 관찰 (결함으로 세지 않음)
차단 유지 → 재확인 성공 → 부모 재조회 실패면 "확정 근무가 남아 있어 취소할 수 없어요"와 "모집 취소 결과"가 함께 보인다(임시 검사로 확인 후 삭제). 요청 기준은 최신 조회·부모 자료로 해제이므로 기준 위반은 아니다. 성공하면 지우는 방법을 검토할 수 있다.

## 미검증
지정 외 테스트, main에서 들어온 다른 기능, 서버 테스트, 실제 DB·Flyway·서버·외부 API·브라우저, 통합·전체 테스트. admin-web·wonbank-api 공백 정리 파일의 테스트는 요청대로 실행하지 않았다.

## 검증자가 수정한 파일
- user-web/tests/farm-schedule-cancellation-screen.test.mjs (끝에 추가)
- user-web/tests/farm-schedule-cancellation-app.test.mjs (끝에 추가)
- 이 폴더의 기록

## 실행 전후 상태
before/, after/ 참고(merge.txt: MERGE_HEAD·MERGE_MSG·MERGE_MODE·스테이징 내용 해시). 병합 커밋 대기 상태 유지.
