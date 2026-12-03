#!/bin/bash
# CHANGE-04 최종 실행(순차, 다른 실행과 동시 실행 없음). 작업 폴더 user-web에서 실행.
cd /c/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web || exit 9
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web/.vite/change-reason-verification
D=docs/verification/2026-12-02-farm-change-reason
FILES="farm-change-reason-api farm-change-reason-hook farm-change-reason-screen farm-change-reason-app farm-applicants-screen farm-applicants-app farm-app-history-screens farm-app-history-app farm-selection-screen farm-selection-app farm-work-cancel-all-app farm-login-app"
mkdir -p $D/per-file-final
echo "start $(date -Iseconds)" > $D/meta.txt
node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false > $D/tsc-output.txt 2>&1; echo "tsc exit $?" >> $D/meta.txt
node node_modules/eslint/bin/eslint.js --no-cache src/farmChangeReasonApi.ts src/useFarmChangeReason.ts src/FarmChangeReasonPanel.tsx src/App.tsx src/FarmApplicants.tsx src/FarmEmployerPostingDetail.tsx src/FarmApplicationHistory.tsx \
  tests/farm-change-reason-support.mjs tests/farm-change-reason-app-support.mjs tests/farm-change-reason-api.test.mjs tests/farm-change-reason-hook.test.mjs tests/farm-change-reason-screen.test.mjs tests/farm-change-reason-app.test.mjs tests/farm-change-reason-defects.test.mjs > $D/eslint-output.txt 2>&1; echo "eslint exit $?" >> $D/meta.txt
: > $D/per-file-final/summary.txt
for f in $FILES; do
  node --test --test-timeout=60000 tests/$f.test.mjs > $D/per-file-final/$f-output.txt 2>&1; c=$?
  echo "$f | exit=$c | $(grep -E '^ℹ (tests|pass|fail)' $D/per-file-final/$f-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $D/per-file-final/summary.txt
done
ARGS=""; for f in $FILES; do ARGS="$ARGS tests/$f.test.mjs"; done
node --test --test-concurrency=1 --test-timeout=60000 $ARGS > $D/node-final-output.txt 2>&1; echo "bundle exit $?" >> $D/meta.txt
# 결함 재현(기대 동작 단언, 결함이 고쳐지기 전에는 실패가 정상) — 일반 묶음과 분리
node --test --test-timeout=60000 tests/farm-change-reason-defects.test.mjs > $D/defects-output.txt 2>&1; echo "defects exit $?" >> $D/meta.txt
echo "end $(date -Iseconds)" >> $D/meta.txt
