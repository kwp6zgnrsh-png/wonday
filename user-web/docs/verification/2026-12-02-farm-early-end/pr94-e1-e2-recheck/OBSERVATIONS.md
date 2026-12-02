# PR #94 E-1·E-2 재검증: 관찰 사항

- 작성: 검증자(Claude), 2026-12-02

## O-1 Codex가 검증자 테스트 블록을 보강했다

- `farm-early-end-screen.test.mjs`는 추적 파일이지만 검증자 블록은 미커밋 상태라 비교 기준이 없다. 그래서 이 세션 기록에서 검증자가 덧붙인 원문과 이후 수정을 재생해 이전 판을 복원했다.
- 대조 결과 E-1 재현 테스트에 단언 5줄이 추가됐고 삭제·완화는 없었다(codex-edits-to-verifier-tests/early-end-screen-diff.txt).

## O-2 구조가 PR #93 수정과 같다

- `ApplicantDetailView`의 바깥 컨테이너·실제 상세·패널·조작 영역 배치와 CSS 변경은 PR #93 R-1 수정과 같은 방식이다.
- 다른 worktree에는 이번에 접근하지 않았다. 이 비교는 이전 검증에서 알게 된 사실을 참고로만 적는다.
- 두 PR을 main에 합칠 때 `FarmApplicants.tsx`가 충돌할 가능성이 높다. 패널 함수(`cancellation`/`earlyEnd`)와 `work-change-panel` 키를 함께 쓰는 형태로 합쳐야 한다. 병합 뒤 두 기능의 화면 테스트를 모두 다시 실행하길 권한다.

## O-3 실행하지 않은 관련 테스트

- 시간 변환·API·훅 테스트는 지시대로 실행하지 않았다. 이번 수정 파일(FarmApplicants.tsx, Farm.css, 테스트 선택자)과 직접 관련이 없다.
- FarmApplicants.tsx를 쓰는 farm-applicant-schedule, farm-app-history-* 등은 범위 밖이라 실행하지 않았다. 구조에 의존하는 선택자가 있을 수 있어 병합 전 실행을 권한다.

## O-4 jsdom과 실제 브라우저

- 포커스·inert·Tab 순환·Escape, 페이지 이벤트는 jsdom 결과다. 실제 브라우저의 포커스 표시와 화면 낭독은 확인하지 않았다.
- 새 CSS 클래스(`.farm-applicant-detail-host`, `.farm-applicant-detail-controls`)의 시각 배치는 확인하지 않았다.
