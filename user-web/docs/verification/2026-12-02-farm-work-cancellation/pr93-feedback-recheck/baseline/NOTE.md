# 기준선 기록 주의

- baseline/summary.txt는 두 실행의 줄이 섞여 있어 공식 수치로 쓰지 않는다.
  - 원인: 이전 세션이 끊기면서 baseline-script.sh 실행(16:20경 시작)이 멈추지 않고 남았다. 이 프로세스와 다시 시작한 실행이 같은 파일에 기록했다.
  - 섞인 줄: `farm-applicants-app | exit=0 |`(수치 없음), applicants-screen 42개(파일 중단).
- 유효한 기준선(Codex 수정 상태, 검증자 보강 전):
  - 개인별 취소 4파일은 다시 시작한 실행의 결과다. api 64/64, hook 41/41, screen 34/34, app 14/14.
  - 기존 회귀 4파일은 baseline-regression-rerun/summary.txt의 결과다(16:21~16:24 단독 순차 실행).
    - applicants-screen 39/42(3 실패, 메모리 부족으로 파일 중단)
    - applicants-app 6/6
    - selection-screen 48/50
    - selection-app 4/6
