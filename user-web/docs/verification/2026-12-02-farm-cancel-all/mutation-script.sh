#!/bin/bash
# CHANGE-05 날짜 전체 취소 변이 확인: 저장소 밖 사본에서 구현을 하나씩 되돌리고 새 단위 테스트 4개 파일(필터·skip 없음)이 실패하는지 본다.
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
A=farmWorkCancelAllApi.ts; H=useFarmWorkCancelAll.ts; P=FarmWorkCancelAllPanel.tsx; D=FarmEmployerPostingDetail.tsx
echo "기준(변이 없음): $(fresh; run | grep -E '^ℹ (tests|fail|skipped|todo)' | awk '{print $2"="$3}' | tr '\n' ' ')"
mutate "M1 재확인 WORK_STATE_CONFLICT도 미확정 해제" $H '["WORK_CANCELLATION_TARGETS_CHANGED","RECRUITMENT_CANCELLED"' '["WORK_STATE_CONFLICT","WORK_CANCELLATION_TARGETS_CHANGED","RECRUITMENT_CANCELLED"'
mutate "M2 재확인 TARGETS_CHANGED를 해제 목록에서 제거" $H '["WORK_CANCELLATION_TARGETS_CHANGED","RECRUITMENT_CANCELLED"' '["RECRUITMENT_CANCELLED"'
mutate "M3 응답 새 취소 인원 대조 제거" $A 'v.newlyCancelledCount!==r.confirmedCount||' ''
mutate "M4 응답 대상 ID 순서 대조 제거" $A 'item.assignmentId!==r.assignmentIds[index]||' ''
mutate "M5 설명 정규화를 String.trim으로" $A 'return value.replace(new RegExp("^"+space+"+|"+space+"+$","gu"),"")||null;' 'void space;return value.trim()||null;'
mutate "M6 길이를 UTF-16 길이로" $A 'if(detail!==null&&Array.from(detail).length>500)' 'if(detail!==null&&detail.length>500)'
mutate "M7 CSRF 헤더 이름 검사 제거" $A '!["x-csrf-token","x-xsrf-token"].includes(entries[0][0].toLowerCase())||' ''
mutate "M8 POST 뒤 /me 확인 제거" $A '   await requireCancelAllEmployer(memberId,controller.signal);
   if(controller.signal.aborted)throw new Error("aborted");
   return read(body);' '   return read(body);'
mutate "M9 이탈 시 전송 이력 미확정 보존 누락" $H 'const unresolved=!task.entry.result&&(task.entry.unresolved||task.sent);' 'const unresolved=!task.entry.result&&task.entry.unresolved;'
mutate "M10 세션 차단 중 결과 숨김 제거" $H 'entry.sessionBlocked?{...entry,result:null,lastSuccess:null}:entry' 'entry'
mutate "M11 상세의 공유 busy 제거(전체 취소)" $D 'actions={{...workCancelAllActions, busy:actionBusy}}' 'actions={workCancelAllActions}'
mutate "M12 상세가 전체 취소 세션 변경을 무시" $D 'const actionSessionError = workCancelAllActions?.sessionError?.sessionChanged ? workCancelAllActions.sessionError : recruitmentCloseActions?.sessionError;' 'const actionSessionError = recruitmentCloseActions?.sessionError;'
mutate "M13 모집 마감이 별도 잠금 사용(공유 해제)" FarmRecruitmentClosePanel.tsx 'import {farmEmployerModalOwners as modalOwners} from "./farmEmployerModalOwners";' 'const modalOwners=new WeakMap<Document,object>();'
mutate "M14 조기종료·완료 확정 차단 제거(화면)" $P '&&detailLength<=500&&!finished;' '&&detailLength<=500;'
mutate "M15 포커스 순환에서 select·textarea 제외" $P '"button:not(:disabled),select:not(:disabled),textarea:not(:disabled),input:not(:disabled),[tabindex=\"0\"]"' '"button:not(:disabled)"'
mutate "M16 조회 중 호출 버튼 비활성 제거" $P 'disabled={loading||actions.busy||status==="REMOVED"}' 'disabled={actions.busy||status==="REMOVED"}'
mutate "M17 WEATHER 세부 사유 필수 검사 제거(화면)" $P '(reasonCode!=="WEATHER"||!!weatherReasonCode)&&' ''
mutate "M18 미확정 중 새 요청 차단 제거" $H '(previous?.unresolved||previous?.phase==="submitting"||' '(previous?.phase==="submitting"||'
