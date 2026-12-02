#!/bin/bash
# PR 피드백 3건 변이 확인: 저장소 밖 사본에서 수정 부분을 하나씩 되돌리고 모집 마감 훅·화면·App 테스트가 실패하는지 본다.
# 포커스 복원 결함 재현 2건("포커스 복원 대상")과 같은 원인으로 실패하는 작업 측 테스트 1건("두 날짜: Tab")은 기준을 깨끗하게 두기 위해 제외한다.
W=/c/Users/HCB/.codex/worktrees/farm-recruitment-close/wonday/user-web
B=/c/Users/HCB/AppData/Local/Temp/claude/c592a1f415e1f9ad/4f6e9423-6b6c-4914-b480-f74ee6027617/scratchpad/rc-mutation
C=$B/copy
export FARM_TEST_VITE_CACHE_DIR="$(cygpath -w $B)\vite-cache"
fresh() { rm -rf "$C/src" "$C/tests"; cp -r "$W/src" "$W/tests" "$C/"; }
run() { (cd "$C" && node --test --test-concurrency=1 --test-skip-pattern="포커스 복원 대상|두 날짜: Tab" tests/farm-recruitment-close-hook.test.mjs tests/farm-recruitment-close-screen.test.mjs tests/farm-recruitment-close-app.test.mjs 2>&1); }
mutate() {
  fresh; local f="$C/src/$2"
  FROM="$3" TO="$4" node -e 'const fs=require("fs");const f=process.argv[1];const s=fs.readFileSync(f,"utf8");const n=s.split(process.env.FROM).length-1;if(n!==1){console.error("anchor count "+n);process.exit(3)}fs.writeFileSync(f,s.replace(process.env.FROM,process.env.TO));' "$f" || { echo "$1: 적용 실패"; return; }
  local out=$(run); echo "$1 | $(echo "$out" | grep -E '^ℹ (tests|fail)' | awk '{print $2"="$3}' | tr '\n' ' ')| 실패: $(echo "$out" | grep -E '^  ✖ ' | sed 's/ ([0-9.]*ms)//;s/^  ✖ //' | sort -u | tr '\n' ';')"
}
echo "기준(변이 없음): $(fresh; run | grep -E '^ℹ (tests|fail|skipped)' | awk '{print $2"="$3}' | tr '\n' ' ')"
mutate "G1 재확인 TARGETS_CHANGED도 미확정 유지(수정 1 되돌림)" useFarmRecruitmentClose.ts 'const targetsRejected=error.status===409&&error.code==="TARGETS_CHANGED"&&!error.outcomeUnknown&&!error.sessionChanged;' 'const targetsRejected=false;'
mutate "G2 모든 재확인 409를 미성공 확정으로 처리" useFarmRecruitmentClose.ts 'const targetsRejected=error.status===409&&error.code==="TARGETS_CHANGED"&&!error.outcomeUnknown&&!error.sessionChanged;' 'const targetsRejected=error.status===409;'
mutate "G3 확인 대기·500에 날짜 목록 전체 숨김(수정 2 되돌림)" FarmEmployerPostingDetail.tsx '  return <article className="farm-job-detail farm-employer-job-detail">' '  if (recruitmentCloseActions && !recruitmentCloseActions.ready) return closeSessionNotice; return <article className="farm-job-detail farm-employer-job-detail">'
mutate "G4 배경 inert 미적용" FarmRecruitmentClosePanel.tsx 'sibling.setAttribute("inert","");' 'void 0;'
mutate "G5 Tab 순환 제거" FarmRecruitmentClosePanel.tsx 'event.preventDefault();choices[(index+(event.shiftKey?-1:1)+choices.length)%choices.length].focus();' 'void index;'
mutate "G6 한 날짜 잠금 검사 제거" FarmRecruitmentClosePanel.tsx 'if(modalOwners.has(document))return;' ''
mutate "G7 이탈 시 잠금 해제 누락" FarmRecruitmentClosePanel.tsx 'cancel(key);if(modalOwners.get(document)===modalOwner.current)modalOwners.delete(document);};' 'cancel(key);};'
mutate "G8 조회 실패 시 잠금 해제 누락" FarmRecruitmentClosePanel.tsx 'finally{if(!opened&&modalOwners.get(document)===modalOwner.current)modalOwners.delete(document);' 'finally{'
mutate "G9 배경 포커스 이동 차단(focusin) 제거" FarmRecruitmentClosePanel.tsx 'document.addEventListener("focusin",focus,true);' ''
mutate "G10 Escape 처리 제거" FarmRecruitmentClosePanel.tsx 'if(event.key==="Escape"){event.preventDefault();event.stopPropagation();setConfirmation(null);}' ''
