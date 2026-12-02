#!/bin/bash
# D-1 수정 로직 변이 확인: 저장소 밖 사본에서 수정 부분을 하나씩 되돌리고 지정 테스트 6파일 중 모집 마감 3파일이 실패하는지 본다.
W=/c/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web
B=/c/Users/HCB/AppData/Local/Temp/claude/c592a1f415e1f9ad/4f6e9423-6b6c-4914-b480-f74ee6027617/scratchpad/rc-mutation
C=$B/copy
export FARM_TEST_VITE_CACHE_DIR="$(cygpath -w $B)\vite-cache"
fresh() { rm -rf "$C/src" "$C/tests"; cp -r "$W/src" "$W/tests" "$C/"; }
run() { (cd "$C" && node --test --test-concurrency=1 tests/farm-recruitment-close-hook.test.mjs tests/farm-recruitment-close-screen.test.mjs tests/farm-recruitment-close-app.test.mjs 2>&1); }
mutate() {
  fresh; local f="$C/src/$2"
  FROM="$3" TO="$4" node -e 'const fs=require("fs");const f=process.argv[1];const s=fs.readFileSync(f,"utf8");const n=s.split(process.env.FROM).length-1;if(n!==1){console.error("anchor count "+n);process.exit(3)}fs.writeFileSync(f,s.replace(process.env.FROM,process.env.TO));' "$f" || { echo "$1: 적용 실패"; return; }
  local out=$(run); echo "$1 | $(echo "$out" | grep -E '^ℹ (tests|fail)' | awk '{print $2"="$3}' | tr '\n' ' ')| 실패: $(echo "$out" | grep -E '^✖ ' | grep -v 'failing tests' | sed 's/ ([0-9.]*ms)//' | sort -u | tr '\n' ';')"
}
echo "기준(변이 없음): $(fresh; run | grep -E '^ℹ (tests|fail)' | awk '{print $2"="$3}' | tr '\n' ' ')"
mutate "F1 blur·확인 대기 때 확인된 세션 변경 오류를 지움" useFarmRecruitmentClose.ts 'const blockView=()=>setView(previous=>({owner,blocked:true,error:previous?.owner===owner&&previous.error?.sessionChanged?previous.error:null}));' 'const blockView=()=>setView({owner,blocked:true,error:null});'
mutate "F2 일시적 /me 실패가 확인된 세션 변경을 덮어씀" useFarmRecruitmentClose.ts 'setView(previous=>({owner,blocked:true,error:previous?.owner===owner&&previous.error?.sessionChanged?previous.error:failure}));' 'setView({owner,blocked:true,error:failure});'
mutate "F3 /me 401·403(FarmAuthError)을 세션 변경으로 보지 않음" useFarmRecruitmentClose.ts 'error instanceof FarmAuthError&&[401,403].includes(error.status??0));' 'false);'
mutate "F4 확인된 계정 변경에도 선택 날짜 지원자 화면 유지" FarmEmployerPostingDetail.tsx 'if (recruitmentCloseActions?.sessionError?.sessionChanged) return closeSessionNotice;' ''
mutate "F5 일시적 실패도 세션 변경으로 분류(상세 전체 숨김)" useFarmRecruitmentClose.ts 'error instanceof FarmAuthError&&[401,403].includes(error.status??0));' 'true);'
