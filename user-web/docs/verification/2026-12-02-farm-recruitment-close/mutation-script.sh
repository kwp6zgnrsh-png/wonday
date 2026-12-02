#!/bin/bash
# 변이 확인: 저장소 밖 임시 사본(user-web의 src·tests·설정)에서 운영 로직을 하나씩 망가뜨리고 신규 테스트 4개가 실패하는지 본다.
W=/c/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web
S=/c/Users/HCB/AppData/Local/Temp/claude/c592a1f415e1f9ad/4f6e9423-6b6c-4914-b480-f74ee6027617/scratchpad/rc-mutation
C=$S/copy
export FARM_TEST_VITE_CACHE_DIR="$(cygpath -w $S)\vite-cache"
fresh() { rm -rf "$C/src" "$C/tests"; cp -r "$W/src" "$W/tests" "$C/"; }
rm -rf "$S/shared"; cp -r "$W/../shared" "$S/shared"  # App이 ../../shared를 가져오므로 사본 옆에 둔다
mkdir -p "$C"; cp "$W"/package.json "$W"/tsconfig*.json "$W"/vite.config.ts "$W"/index.html "$C/"; [ -e "$C/node_modules" ] || cmd //c mklink //J "$(cygpath -w $C/node_modules)" "$(cygpath -w $W/node_modules)" >/dev/null
run() { (cd "$C" && node --test --test-concurrency=1 --test-skip-pattern="기존 지원자 선정" tests/farm-recruitment-close-api.test.mjs tests/farm-recruitment-close-hook.test.mjs tests/farm-recruitment-close-screen.test.mjs tests/farm-recruitment-close-app.test.mjs 2>&1); }
mutate() { # name file from to
  fresh; local f="$C/src/$2"; local before=$(sha256sum "$f"); FROM="$3" TO="$4" node -e 'const fs=require("fs");const f=process.argv[1];const s=fs.readFileSync(f,"utf8");const n=s.split(process.env.FROM).length-1;if(n!==1){console.error("anchor count "+n);process.exit(3)}fs.writeFileSync(f,s.replace(process.env.FROM,process.env.TO));' "$f" || { echo "$1: 적용 실패"; return; }
  [ "$before" != "$(sha256sum "$f")" ] || { echo "$1: 변경 없음"; return; }
  local out=$(run); local fail=$(echo "$out" | grep -E "^ℹ fail" | awk '{print $3}'); local tests=$(echo "$out" | grep -E "^ℹ tests" | awk '{print $3}')
  local files=$(echo "$out" | grep -E "^test at tests" | sed -E 's/test at tests.(farm-recruitment-close-[a-z]+).*/\1/' | sort -u | tr '\n' ' ')
  echo "$1 | tests=$tests fail=$fail | 실패 파일: $files"
}
echo "기준(변이 없음):"; fresh; run | grep -E "^ℹ (tests|pass|fail)"
mutate "M1 새 제출이 이전 성공(lastSuccess)을 버림" useFarmRecruitmentClose.ts 'lastSuccess:previous?.lastSuccess??null' 'lastSuccess:null'
mutate "M2 세션 차단 중 lastSuccess 노출" useFarmRecruitmentClose.ts 'entry.sessionBlocked?{...entry,result:null,lastSuccess:null}:entry' 'entry.sessionBlocked?{...entry,result:null}:entry'
mutate "M3 재확인 실패가 선행 미확정을 해제" useFarmRecruitmentClose.ts 'const unresolved=!entry.result&&(entry.unresolved||error.outcomeUnknown);' 'const unresolved=!entry.result&&error.outcomeUnknown;'
mutate "M4 미확정 중 새 키 제출 허용" useFarmRecruitmentClose.ts '(previous?.unresolved||previous?.phase==="submitting"' '(previous?.phase==="submitting"'
mutate "M5 본문에 인원 추가 전송" farmRecruitmentCloseApi.ts 'init.body=JSON.stringify({expectedTargetsVersion:r.expectedTargetsVersion})' 'init.body=JSON.stringify({expectedTargetsVersion:r.expectedTargetsVersion,confirmedCount:r.confirmedCount})'
mutate "M6 CSRF 뒤 두 번째 /me 생략" farmRecruitmentCloseApi.ts '     await requireCloseEmployer(memberId,controller.signal);' '     void 0;'
mutate "M7 미선정 인원을 요청 당시 대기와 대조하지 않음" farmRecruitmentCloseApi.ts 'v.closureId===null||v.notSelectedCount!==r.pendingCount' 'v.closureId===null'
mutate "M8 409 등 명확한 거절을 미확정으로 분류" farmRecruitmentCloseApi.ts 'rejectedStatus,code,false,false,sent' 'rejectedStatus,code,sent,false,sent'
mutate "M9 preview 뒤 확인창 없이 자동 제출" FarmRecruitmentClosePanel.tsx 'setConfirmation({preview,request});' 'void actions.submit(request);'
mutate "M10 전송 뒤 이탈을 미전송으로 처리" useFarmRecruitmentClose.ts 'const unresolved=!task.entry.result&&(task.entry.unresolved||task.sent);' 'const unresolved=!task.entry.result&&task.entry.unresolved;'
mutate "M11 탭 숨김이 확인창을 닫지 않음" FarmRecruitmentClosePanel.tsx 'const hide=()=>{lookup.current?.abort();lookup.current=null;setConfirmation(null);' 'const hide=()=>{lookup.current?.abort();lookup.current=null;'
mutate "M12 preview 근로자 ID 중복 검사 제거" farmRecruitmentCloseApi.ts 'new Set(items.map(x=>x.workerId)).size!==items.length||' ''
mutate "M13 다른 회원 기록 노출(회원 필터 제거)" useFarmRecruitmentClose.ts 'filter(([,entry])=>entry.memberId===memberId)' 'filter(()=>true)'
