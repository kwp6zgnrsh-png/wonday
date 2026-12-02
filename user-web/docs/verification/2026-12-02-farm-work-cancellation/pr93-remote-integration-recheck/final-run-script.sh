#!/bin/bash
# PR #93 원격 통합 재검증 최종 실행(순차, 다른 실행과 동시 실행 없음). 작업 폴더 user-web에서 실행. 검증자 테스트 변경 없음.
cd /c/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web/.vite/pr93-remote-integration-recheck
D=docs/verification/2026-12-02-farm-work-cancellation/pr93-remote-integration-recheck
FILES="auth-bottom-navigation farm-app-history-app farm-applicants-app farm-cancel-all-pr91-recheck farm-condition-confirmation-app farm-employer-app farm-insurance-guide-app farm-job-create-app farm-job-list-app farm-login-app farm-recruitment-close-app farm-salary-app farm-selection-app farm-work-cancel-all-app farm-work-cancellation-app insurance-auth-app insurance-claim-app insurance-enrollment-app insurance-platform-app insurance-product-app insurance-salary-reward-app"
mkdir -p $D/per-file-final
echo "start $(date -Iseconds)" > $D/meta.txt
node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false > $D/tsc-output.txt 2>&1; echo "tsc exit $?" >> $D/meta.txt
node node_modules/eslint/bin/eslint.js --no-cache src/FarmEmployerPostingDetail.tsx src/App.tsx > $D/eslint-output.txt 2>&1; echo "eslint exit $?" >> $D/meta.txt
(cd .. && git diff --check) > $D/git-diff-check.txt 2>&1; echo "git diff --check exit $?" >> $D/meta.txt
: > $D/per-file-final/summary.txt
for f in $FILES; do
  node --test --test-timeout=60000 tests/$f.test.mjs > $D/per-file-final/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/per-file-final/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/per-file-final/summary.txt
done
ARGS=""; for f in $FILES; do ARGS="$ARGS tests/$f.test.mjs"; done
node --test --test-concurrency=1 --test-timeout=60000 $ARGS > $D/node-final-output.txt 2>&1; echo "bundle exit $?" >> $D/meta.txt
echo "end $(date -Iseconds)" >> $D/meta.txt
