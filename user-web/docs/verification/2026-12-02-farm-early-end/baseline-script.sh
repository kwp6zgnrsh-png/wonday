#!/bin/bash
# 기준선: 구현 반영 상태, 검증자 테스트 수정 전. 기존 영향 7파일 파일별 단독 실행.
cd /c/Users/HCB/.codex/worktrees/farm-work-early-end/wonday/user-web
R=docs/verification/2026-12-02-farm-early-end/baseline
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-work-early-end/wonday/user-web/.vite/early-end-verification
: > $R/summary.txt
for b in farm-applicants-screen farm-applicants-app farm-selection-screen farm-selection-app farm-employer-app farm-recruitment-close-app farm-login-app; do
  s=$(date +%H:%M:%S); node --test tests/$b.test.mjs > $R/$b-output.txt 2>&1; ec=$?
  echo "$b | start $s | exit $ec | $(grep -E '^ℹ (tests|pass|fail|cancelled|skipped|todo)' $R/$b-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $R/summary.txt
done
for x in $R/*.txt; do sed -i 's/[ \t\r]*$//' "$x"; done
