# 최신 main 통합 기록

작성일: 2026-12-01
작업 폴더: C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday
브랜치: codex/farm-employer-jobs
HEAD: 766f62c
MERGE_HEAD: bfcd13e (fetch 후 origin/main)

## 통합 상태

git merge --no-commit --no-ff origin/main으로 반영했다. 병합 커밋은 만들지 않았다.
충돌 파일은 user-web/src/App.tsx와 user-web/tests/farm-login-app.test.mjs 두 개였으며 둘 다 해결하고 git add로 해결 표시했다. 다른 자동 병합 파일의 스테이징은 유지했다.

- App: 사용하지 않는 과거 고용주 모의 조회·계좌 타입 import 대신 서버 계좌 카드 import를 유지했다. 고용주 실제 목록·상세·집계 및 main의 근로자 서버 계좌 카드·일회성 외부 진입 처리를 함께 보존했다.
- 로그인 테스트: 고용주 mine과 근로자 급여 계좌·APP-04 모의 응답을 모두 유지했다. /me 기대값은 4 + (근로자 APP-04 조회 수 + 급여 계좌 조회 수 + 고용주 mine 조회 수) × 2로 통합했다. 고용주가 근로자 API를 호출하지 않는 단언, 근로자 계좌 1회 단언, 준비 응답 소진 단언을 유지했다.
- README와 FarmDiscovery는 자동 병합됐으며 급여 계좌와 고용주 집계 표시 계약을 함께 확인했다.

## 확인 범위

- 미해결 index 항목 0, src·tests·README 충돌 표시 없음.
- 작업 트리·스테이징 git diff --check 통과.
- 프런트 tsc --noEmit 통과.
- 로그인 테스트 node --check 통과(구문 검사이며 테스트 실행 아님).
- App.tsx·FarmDiscovery.tsx ESLint 통과.

기존 Java 86개, 최초 Node 184개 통과·todo 1개, F01 재검증 66개 통과 기록은 main 통합 전 결과다. 통합 후 통과로 재해석하거나 합산하지 않는다. 다음 단계는 통합 영향 단위 테스트 재검증이다.

공고 등록 worktree와 원래 wonday의 작업 파일은 변경하지 않았다. 테스트·DB·서버·시연 자료·커밋·푸시는 실행하지 않았다. fetch로 공유 원격 추적 참조만 갱신했다.
