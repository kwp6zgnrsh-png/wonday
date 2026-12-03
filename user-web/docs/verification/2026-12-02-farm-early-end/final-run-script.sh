#!/bin/bash
# 개인별 조기 종료 최종 실행: tsc·ESLint → 파일별 12개 → 묶음(순차, 다른 실행과 동시 실행 없음).
cd /c/Users/HCB/.codex/worktrees/farm-work-early-end/wonday/user-web
R=docs/verification/2026-12-02-farm-early-end
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-work-early-end/wonday/user-web/.vite/early-end-verification
: > $R/meta.txt
s=$(date -Iseconds); node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false > $R/tsc-output.txt 2>&1; echo "tsc: start $s end $(date -Iseconds) exit $?" >> $R/meta.txt
s=$(date -Iseconds); node node_modules/eslint/bin/eslint.js --no-cache src/farmEarlyEndTime.ts src/farmEarlyEndApi.ts src/useFarmEarlyEnd.ts src/FarmApplicantEarlyEnd.tsx src/FarmApplicants.tsx src/FarmEmployerPostingDetail.tsx src/App.tsx tests/farm-early-end-support.mjs tests/farm-early-end-time.test.mjs tests/farm-early-end-api.test.mjs tests/farm-early-end-hook.test.mjs tests/farm-early-end-screen.test.mjs tests/farm-early-end-app.test.mjs tests/farm-login-app.test.mjs > $R/eslint-output.txt 2>&1; echo "eslint: start $s end $(date -Iseconds) exit $?" >> $R/meta.txt
FILES="tests/farm-early-end-time.test.mjs tests/farm-early-end-api.test.mjs tests/farm-early-end-hook.test.mjs tests/farm-early-end-screen.test.mjs tests/farm-early-end-app.test.mjs tests/farm-applicants-screen.test.mjs tests/farm-applicants-app.test.mjs tests/farm-selection-screen.test.mjs tests/farm-selection-app.test.mjs tests/farm-employer-app.test.mjs tests/farm-recruitment-close-app.test.mjs tests/farm-login-app.test.mjs"
mkdir -p $R/per-file-final; : > $R/per-file-final/summary.txt
for f in $FILES; do b=$(basename $f .test.mjs); s=$(date +%H:%M:%S); node --test $f > $R/per-file-final/$b-output.txt 2>&1; ec=$?; echo "$b | start $s | exit $ec | $(grep -E '^ℹ (tests|pass|fail|cancelled|skipped|todo)' $R/per-file-final/$b-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $R/per-file-final/summary.txt; done
s=$(date -Iseconds); node --test --test-concurrency=1 $FILES > $R/node-final-output.txt 2>&1; echo "bundle(순차 12파일): start $s end $(date -Iseconds) exit $?" >> $R/meta.txt
for x in $R/meta.txt $R/tsc-output.txt $R/eslint-output.txt $R/node-final-output.txt $R/per-file-final/*.txt; do sed -i 's/[ \t\r]*$//' "$x"; done
echo DONE
