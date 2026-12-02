#!/bin/bash
# PR #91 피드백 재검증 최종 실행(순차, 다른 실행과 동시 실행 없음). 작업 폴더 user-web에서 실행.
cd /c/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web/.vite/pr91-feedback-recheck
D=docs/verification/2026-12-02-farm-cancel-all/pr91-feedback-recheck
FILES="farm-work-cancel-all-hook farm-work-cancel-all-app farm-employer-hook farm-cancel-all-pr91-recheck farm-work-cancel-all-screen farm-employer-app farm-recruitment-close-app farm-login-app farm-applicants-app farm-selection-app farm-job-list-app"
mkdir -p $D/per-file-final
echo "start $(date -Iseconds)" > $D/meta.txt
node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false > $D/tsc-output.txt 2>&1; echo "tsc exit $?" >> $D/meta.txt
node node_modules/eslint/bin/eslint.js --no-cache src/App.tsx src/useFarmWorkCancelAll.ts src/useFarmEmployerJobs.ts src/farmEmployerJobApi.ts src/FarmWorkCancelAllPanel.tsx tests/farm-work-cancel-all-hook.test.mjs tests/farm-work-cancel-all-app.test.mjs tests/farm-employer-hook.test.mjs tests/farm-cancel-all-pr91-recheck.test.mjs > $D/eslint-output.txt 2>&1; echo "eslint exit $?" >> $D/meta.txt
: > $D/per-file-final/summary.txt
for f in $FILES; do
  node --test tests/$f.test.mjs > $D/per-file-final/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/per-file-final/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/per-file-final/summary.txt
done
ARGS=""; for f in $FILES; do ARGS="$ARGS tests/$f.test.mjs"; done
node --test --test-concurrency=1 $ARGS > $D/node-final-output.txt 2>&1; echo "bundle exit $?" >> $D/meta.txt
echo "end $(date -Iseconds)" >> $D/meta.txt
