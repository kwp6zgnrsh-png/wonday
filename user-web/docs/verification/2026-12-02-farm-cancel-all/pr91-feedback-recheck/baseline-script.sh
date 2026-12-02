#!/bin/bash
# 기준(Codex 수정 반영 상태, 검증자 테스트 수정 전): 대상 7파일 파일별 단독 실행.
cd /c/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web
R=docs/verification/2026-12-02-farm-cancel-all/pr91-feedback-recheck/baseline
export FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web/.vite/pr91-feedback-recheck
: > $R/summary.txt
for b in farm-work-cancel-all-hook farm-work-cancel-all-app farm-employer-hook farm-work-cancel-all-screen farm-employer-app farm-recruitment-close-app farm-login-app; do
  s=$(date +%H:%M:%S); node --test tests/$b.test.mjs > $R/$b-output.txt 2>&1; ec=$?
  echo "$b | start $s | exit $ec | $(grep -E '^ℹ (tests|pass|fail|cancelled|skipped|todo)' $R/$b-output.txt | awk '{print $2"="$3}' | tr '\n' ' ')" >> $R/summary.txt
done
for x in $R/*.txt; do sed -i 's/[ \t\r]*$//' "$x"; done
