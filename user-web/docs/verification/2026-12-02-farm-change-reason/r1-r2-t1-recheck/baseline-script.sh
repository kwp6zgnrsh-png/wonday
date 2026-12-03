#!/bin/bash
# 기준선: Codex R-1·R-2·T-1 수정 상태(검증자 보강 전), 요청 12파일을 파일별 단독 순차 실행
cd /c/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web/.vite/change-reason-r1-r2-t1-recheck
D=docs/verification/2026-12-02-farm-change-reason/r1-r2-t1-recheck/baseline; mkdir -p $D; : > $D/summary.txt
for f in farm-change-reason-api farm-change-reason-hook farm-change-reason-screen farm-change-reason-app farm-change-reason-regressions farm-change-reason-d1-d3-recheck farm-applicants-screen farm-applicants-app farm-selection-screen farm-selection-app farm-app-history-screens farm-app-history-app; do
  node --test --test-timeout=60000 tests/$f.test.mjs > $D/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/summary.txt
done
