#!/bin/bash
# 기준선: 원격 통합 + FarmEmployerPostingDetail 문법 수정 상태(검증자 변경 없음), 요청 21파일 단독 순차 실행
cd /c/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web/.vite/pr93-remote-integration-recheck
D=docs/verification/2026-12-02-farm-work-cancellation/pr93-remote-integration-recheck/baseline; mkdir -p $D; : > $D/summary.txt
for f in auth-bottom-navigation farm-app-history-app farm-applicants-app farm-cancel-all-pr91-recheck farm-condition-confirmation-app farm-employer-app farm-insurance-guide-app farm-job-create-app farm-job-list-app farm-login-app farm-recruitment-close-app farm-salary-app farm-selection-app farm-work-cancel-all-app farm-work-cancellation-app insurance-auth-app insurance-claim-app insurance-enrollment-app insurance-platform-app insurance-product-app insurance-salary-reward-app; do
  node --test --test-timeout=60000 tests/$f.test.mjs > $D/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/summary.txt
done
