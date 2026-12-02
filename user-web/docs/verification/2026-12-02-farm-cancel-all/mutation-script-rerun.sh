#!/bin/bash
# 1차 변이 확인 뒤 재실행: M8은 여러 줄 기준 문자열이 맞지 않아 적용 실패 → 한 줄 기준으로 다시 적용. M10은 미검출 → 훅 보완 테스트 1건 추가 뒤 재실행.
W=/c/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web
B=/c/Users/HCB/AppData/Local/Temp/claude/c592a1f415e1f9ad/4f6e9423-6b6c-4914-b480-f74ee6027617/scratchpad/rc-mutation
C=$B/copy
export FARM_TEST_VITE_CACHE_DIR="$(cygpath -w $B)\vite-cache"
fresh() { rm -rf "$C/src" "$C/tests"; cp -r "$W/src" "$W/tests" "$C/"; }
run() { (cd "$C" && node --test --test-concurrency=1 tests/farm-work-cancel-all-api.test.mjs tests/farm-work-cancel-all-hook.test.mjs tests/farm-work-cancel-all-screen.test.mjs tests/farm-work-cancel-all-app.test.mjs 2>&1); }
mutate() {
  fresh; local f="$C/src/$2"
  FROM="$3" TO="$4" node -e 'const fs=require("fs");const f=process.argv[1];const s=fs.readFileSync(f,"utf8");const n=s.split(process.env.FROM).length-1;if(n!==1){console.error("anchor count "+n);process.exit(3)}fs.writeFileSync(f,s.replace(process.env.FROM,process.env.TO));' "$f" || { echo "$1: 적용 실패"; return; }
  local out=$(run); echo "$1 | $(echo "$out" | grep -E '^ℹ (tests|fail)' | awk '{print $2"="$3}' | tr '\n' ' ')| 실패 예: $(echo "$out" | grep -E '^  ✖ ' | sed 's/ ([0-9.]*ms)//;s/^  ✖ //' | sort -u | head -3 | tr '\n' ';')"
}
echo "기준(변이 없음, 보완 후): $(fresh; run | grep -E '^ℹ (tests|fail|skipped|todo)' | awk '{print $2"="$3}' | tr '\n' ' ')"
mutate "M8 POST 뒤 /me 확인 제거(한 줄 기준)" farmWorkCancelAllApi.ts 'if(response.status!==200)throw new FarmWorkCancelAllError(sent?unknown:"최신 모집 명단을 불러오지 못했어요.",response.status,null,sent,false,sent);' 'if(response.status!==200)throw new FarmWorkCancelAllError(sent?unknown:"최신 모집 명단을 불러오지 못했어요.",response.status,null,sent,false,sent);return read(body);'
mutate "M10 세션 차단 중 결과 숨김 제거(보완 후)" useFarmWorkCancelAll.ts 'entry.sessionBlocked?{...entry,result:null,lastSuccess:null}:entry' 'entry'
