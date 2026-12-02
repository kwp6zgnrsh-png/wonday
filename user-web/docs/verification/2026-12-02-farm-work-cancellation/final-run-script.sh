#!/bin/bash
# 개인별 시작 전 취소 최종 실행: tsc·ESLint → 파일별 11개 → 묶음(동시 실행 없음, 순차).
cd /c/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web
R=docs/verification/2026-12-02-farm-work-cancellation
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-work-cancellation/wonday/user-web/.vite/work-cancellation-verification
: > $R/meta.txt
s=$(date -Iseconds); node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false > $R/tsc-output.txt 2>&1; echo "tsc: start $s end $(date -Iseconds) exit $?" >> $R/meta.txt
s=$(date -Iseconds); node node_modules/eslint/bin/eslint.js --no-cache src/farmWorkCancellationApi.ts src/useFarmWorkCancellation.ts src/FarmApplicantCancellation.tsx src/FarmApplicants.tsx src/FarmEmployerPostingDetail.tsx src/App.tsx tests/farm-work-cancellation-support.mjs tests/farm-work-cancellation-api.test.mjs tests/farm-work-cancellation-hook.test.mjs tests/farm-work-cancellation-screen.test.mjs tests/farm-work-cancellation-app.test.mjs tests/farm-login-app.test.mjs > $R/eslint-output.txt 2>&1; echo "eslint: start $s end $(date -Iseconds) exit $?" >> $R/meta.txt
FILES="tests/farm-work-cancellation-api.test.mjs tests/farm-work-cancellation-hook.test.mjs tests/farm-work-cancellation-screen.test.mjs tests/farm-work-cancellation-app.test.mjs tests/farm-applicants-screen.test.mjs tests/farm-applicants-app.test.mjs tests/farm-selection-screen.test.mjs tests/farm-selection-app.test.mjs tests/farm-employer-app.test.mjs tests/farm-recruitment-close-app.test.mjs tests/farm-login-app.test.mjs"
mkdir -p $R/per-file-final; : > $R/per-file-final/summary.txt
for f in $FILES; do b=$(basename $f .test.mjs); s=$(date +%H:%M:%S); node --test $f > $R/per-file-final/$b-output.txt 2>&1; ec=$?; echo "$b | start $s | exit $ec | $(grep -E '^ℹ (tests|pass|fail|cancelled|skipped|todo)' $R/per-file-final/$b-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $R/per-file-final/summary.txt; done
s=$(date -Iseconds); node --test --test-concurrency=1 $FILES > $R/node-final-output.txt 2>&1; echo "bundle(순차 11파일): start $s end $(date -Iseconds) exit $?" >> $R/meta.txt
for x in $R/meta.txt $R/tsc-output.txt $R/eslint-output.txt $R/node-final-output.txt $R/per-file-final/*.txt; do sed -i 's/[ \t\r]*$//' "$x"; done
echo DONE
