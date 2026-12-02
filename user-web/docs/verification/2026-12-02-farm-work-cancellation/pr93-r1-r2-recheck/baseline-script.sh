#!/bin/bash
# 기준선: Codex R-1·R-2 수정 상태(검증자 보강 전), 요청 8파일을 파일별 단독 순차 실행
cd /c/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web/.vite/pr93-r1-r2-recheck
D=docs/verification/2026-12-02-farm-work-cancellation/pr93-r1-r2-recheck/baseline; mkdir -p $D; : > $D/summary.txt
for f in farm-work-cancellation-api farm-work-cancellation-hook farm-work-cancellation-screen farm-work-cancellation-app farm-applicants-screen farm-applicants-app farm-selection-screen farm-selection-app; do
  node --test --test-timeout=60000 tests/$f.test.mjs > $D/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/summary.txt
done
