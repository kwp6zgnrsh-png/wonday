#!/bin/bash
# 기준선: Codex 구현 상태(검증자 테스트 추가 전), 영향 기존 테스트를 파일별 단독 실행
cd /c/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web/.vite/change-reason-verification
D=docs/verification/2026-12-02-farm-change-reason/baseline; mkdir -p $D; : > $D/summary.txt
for f in farm-applicants-screen farm-applicants-app farm-app-history-screens farm-app-history-app farm-selection-screen farm-selection-app farm-work-cancel-all-app farm-login-app; do
  node --test tests/$f.test.mjs > $D/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/summary.txt
done
