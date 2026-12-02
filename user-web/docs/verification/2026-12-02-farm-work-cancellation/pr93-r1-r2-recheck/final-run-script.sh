#!/bin/bash
# PR #93 R-1·R-2 재검증 최종 실행(순차, 다른 실행과 동시 실행 없음). 작업 폴더 user-web에서 실행.
cd /c/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web/.vite/pr93-r1-r2-recheck
D=docs/verification/2026-12-02-farm-work-cancellation/pr93-r1-r2-recheck
FILES="farm-work-cancellation-api farm-work-cancellation-hook farm-work-cancellation-screen farm-work-cancellation-app farm-applicants-screen farm-applicants-app farm-selection-screen farm-selection-app"
mkdir -p $D/per-file-final
echo "start $(date -Iseconds)" > $D/meta.txt
node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false > $D/tsc-output.txt 2>&1; echo "tsc exit $?" >> $D/meta.txt
node node_modules/eslint/bin/eslint.js --no-cache src/FarmApplicants.tsx src/FarmApplicantCancellation.tsx src/farmWorkCancellationApi.ts src/useFarmWorkCancellation.ts \
  tests/farm-work-cancellation-api.test.mjs tests/farm-work-cancellation-hook.test.mjs tests/farm-work-cancellation-screen.test.mjs tests/farm-work-cancellation-app.test.mjs \
  tests/farm-selection-screen.test.mjs tests/farm-selection-app.test.mjs tests/farm-applicants-app.test.mjs > $D/eslint-output.txt 2>&1; echo "eslint exit $?" >> $D/meta.txt
: > $D/per-file-final/summary.txt
for f in $FILES; do
  node --test --test-timeout=60000 tests/$f.test.mjs > $D/per-file-final/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/per-file-final/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/per-file-final/summary.txt
done
ARGS=""; for f in $FILES; do ARGS="$ARGS tests/$f.test.mjs"; done
node --test --test-concurrency=1 --test-timeout=60000 $ARGS > $D/node-final-output.txt 2>&1; echo "bundle exit $?" >> $D/meta.txt
echo "end $(date -Iseconds)" >> $D/meta.txt
