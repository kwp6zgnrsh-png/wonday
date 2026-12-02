#!/bin/bash
# F-1 수정 변이 확인: 저장소 밖 사본에서 포커스 복원 수정을 하나씩 되돌리고 화면 테스트 파일 전체가 실패하는지 본다(필터 없음).
W=/c/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web
B=/c/Users/HCB/AppData/Local/Temp/claude/c592a1f415e1f9ad/4f6e9423-6b6c-4914-b480-f74ee6027617/scratchpad/rc-mutation
C=$B/copy
export FARM_TEST_VITE_CACHE_DIR="$(cygpath -w $B)\vite-cache"
fresh() { rm -rf "$C/src" "$C/tests"; cp -r "$W/src" "$W/tests" "$C/"; }
run() { (cd "$C" && node --test --test-concurrency=1 tests/farm-recruitment-close-screen.test.mjs 2>&1); }
mutate() {
  fresh; local f="$C/src/$2"
  FROM="$3" TO="$4" node -e 'const fs=require("fs");const f=process.argv[1];const s=fs.readFileSync(f,"utf8");const n=s.split(process.env.FROM).length-1;if(n!==1){console.error("anchor count "+n);process.exit(3)}fs.writeFileSync(f,s.replace(process.env.FROM,process.env.TO));' "$f" || { echo "$1: 적용 실패"; return; }
  local out=$(run); echo "$1 | $(echo "$out" | grep -E '^ℹ (tests|fail)' | awk '{print $2"="$3}' | tr '\n' ' ')| 실패: $(echo "$out" | grep -E '^  ✖ ' | sed 's/ ([0-9.]*ms)//;s/^  ✖ //' | sort -u | tr '\n' ';')"
}
P=FarmRecruitmentClosePanel.tsx
echo "기준(변이 없음): $(fresh; run | grep -E '^ℹ (tests|fail|skipped)' | awk '{print $2"="$3}' | tr '\n' ' ')"
mutate "M1 조회 중 호출 버튼 언마운트(수정 전 구조)" $P '{checking?<p role="status">모집 마감 결과를 확인하고 있어요.</p>:<>' '{loading||checking?<p role="status">모집 마감 결과를 확인하고 있어요.</p>:<>'
mutate "M2 조회 중 버튼 비활성 제거" $P 'disabled={loading||actions.busy||status==="REMOVED"}' 'disabled={actions.busy||status==="REMOVED"}'
mutate "M3 호출 버튼 포커스 복원 제거" $P 'if(trigger?.isConnected&&!trigger.disabled)trigger.focus();' 'if(false)trigger.focus();'
mutate "M4 패널 대체 포커스 제거" $P 'else if(panel?.isConnected)panel.focus();' ''
mutate "M5 패널 tabIndex 제거" $P '<section ref={panelRef} tabIndex={-1} className' '<section ref={panelRef} className'
mutate "M6 비활성 버튼 검사 제거" $P 'if(trigger?.isConnected&&!trigger.disabled)trigger.focus();' 'if(trigger?.isConnected)trigger.focus();'
mutate "M7 연결 검사 제거(떨어진 버튼에도 focus)" $P 'if(trigger?.isConnected&&!trigger.disabled)trigger.focus();' 'if(trigger&&!trigger.disabled)trigger.focus();'
