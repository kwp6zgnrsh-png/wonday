#!/usr/bin/env bash
# 근무 완료 단위 검증 실행 스크립트(검증자, 2026-12-02). 작업 폴더 user-web에서 실행. 파일별 단독 순차 → 묶음(--test-concurrency=1).
set -u
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web/.vite/farm-work-completion
R=docs/verification/2026-12-02-farm-work-completion
NEW="farm-work-completion-api farm-work-completion-hook farm-work-completion-screen farm-work-completion-app"
OLD="farm-applicants-screen farm-applicants-app farm-selection-screen farm-selection-app farm-work-cancellation-screen farm-work-cancellation-app farm-early-end-screen farm-early-end-app farm-employer-app farm-work-cancel-all-app farm-recruitment-close-app"
mkdir -p $R/per-file
: > $R/per-file/summary.txt
for f in $NEW $OLD; do
  node --test --test-timeout=120000 tests/$f.test.mjs > $R/per-file/$f.txt 2>&1
  echo "$f exit=$? $(grep -E '^ℹ (tests|pass|fail|cancelled|skipped|todo) ' $R/per-file/$f.txt | tr '\n' ' ')" >> $R/per-file/summary.txt
done
files=""; for f in $NEW $OLD; do files="$files tests/$f.test.mjs"; done
node --test --test-concurrency=1 --test-timeout=120000 $files > $R/bundle-output.txt 2>&1
echo "bundle exit=$?" > $R/bundle-meta.txt
grep -E '^ℹ ' $R/bundle-output.txt >> $R/bundle-meta.txt
