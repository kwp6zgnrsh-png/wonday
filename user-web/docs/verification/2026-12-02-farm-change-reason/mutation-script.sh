#!/bin/bash
# CHANGE-04 변이 확인: 저장소 밖 임시 사본에서 운영 코드를 한 곳씩 바꾸고 신규 테스트 4파일이 실패하는지 본다.
# 작업 폴더는 복사 원본으로 읽기만 한다. 사본의 node_modules는 작업 폴더와 같은 기존 설치를 가리키는 junction(읽기만)이다.
W=/c/Users/HCB/.codex/worktrees/farm-change-reason/wonday/user-web
B=/c/Users/HCB/AppData/Local/Temp/claude/c592a1f415e1f9ad/ea647ef1-2a28-42e8-b709-565bf418611a/scratchpad/cr-mutation
C=$B/copy
export FARM_TEST_VITE_CACHE_DIR="$(cygpath -w $B)\vite-cache"
rm -rf "$B/shared"; cp -r "$W/../shared" "$B/shared" 2>/dev/null
mkdir -p "$C"; cp "$W"/package.json "$W"/tsconfig*.json "$W"/vite.config.ts "$W"/index.html "$C/"
[ -e "$C/node_modules" ] || cmd //c mklink //J "$(cygpath -w $C/node_modules)" "C:\\Users\\HCB\\Desktop\\wonday\\user-web\\node_modules" >/dev/null
fresh() { rm -rf "$C/src" "$C/tests"; cp -r "$W/src" "$W/tests" "$C/"; }
run() { (cd "$C" && node --test --test-concurrency=1 --test-timeout=60000 tests/farm-change-reason-api.test.mjs tests/farm-change-reason-hook.test.mjs tests/farm-change-reason-screen.test.mjs tests/farm-change-reason-app.test.mjs 2>&1); }
mutate() { # 이름 파일 원문 대체문
  fresh; local f="$C/src/$2"; local before=$(sha256sum "$f" | cut -d' ' -f1)
  FROM="$3" TO="$4" node -e 'const fs=require("fs");const f=process.argv[1];const s=fs.readFileSync(f,"utf8");const n=s.split(process.env.FROM).length-1;if(n!==1){console.error("anchor count "+n);process.exit(3)}fs.writeFileSync(f,s.replace(process.env.FROM,process.env.TO));' "$f" || { echo "$1 | 적용 실패"; return; }
  [ "$before" != "$(sha256sum "$f" | cut -d' ' -f1)" ] || { echo "$1 | 변경 없음"; return; }
  local out=$(run); local fail=$(echo "$out" | grep -E "^ℹ fail" | awk '{print $3}'); local tests=$(echo "$out" | grep -E "^ℹ tests" | awk '{print $3}')
  local files=$(echo "$out" | grep -E "^test at tests" | sed -E 's/test at tests.(farm-change-reason-[a-z]+)\.test.*/\1/' | sort -u | tr '\n' ' ')
  echo "$1 | tests=$tests fail=$fail | 실패 파일: $files"
}
if [ -z "$ONLY" ]; then echo "기준(변이 없음): $(fresh; run | grep -E '^ℹ (tests|pass|fail)' | awk '{print $2"="$3}' | tr '\n' ' ')"; fi
m() { if [ -z "$ONLY" ] || [[ " $ONLY " == *" ${1%% *} "* ]]; then mutate "$@"; fi; }
A=farmChangeReasonApi.ts; H=useFarmChangeReason.ts; P=FarmChangeReasonPanel.tsx
m "A1 조회·저장 뒤 /me 재확인 생략" $A 'await same(); if (controller.signal.aborted) throw new Error("aborted");' 'if (controller.signal.aborted) throw new Error("aborted");'
m "A2 CSRF 헤더 이름 검사 제거" $A '!["x-csrf-token", "x-xsrf-token"].includes(entries[0][0].toLowerCase()) || ' ''
m "A3 CSRF 뒤 /me 확인 생략" $A $'다시 시도해 주세요.");\n      await same();' '다시 시도해 주세요.");'
m "A4 끝 FEFF도 공백으로 제거" $A '\u3000]+$/g' '\u3000\ufeff]+$/g'
m "A5 500자 제한을 UTF-16 길이로" $A 'Array.from(detail).length > 500' 'detail.length > 500'
m "A6 버전 Long 범위 검사 제거" $A 'BigInt(v) <= 9223372036854775807n' 'true'
m "A7 비기상 사유의 세부 사유 허용" $A '!weather.includes(value.weatherReasonCode ?? "") : value.weatherReasonCode !== null' '!weather.includes(value.weatherReasonCode ?? "") : false'
m "A8 PUT 5xx를 거절(결과 확정)로 분류" $A '[400, 404, 409, 415].includes(response.status)' '[400, 404, 409, 415, 500, 502, 503].includes(response.status)'
m "A9 시각을 밀리초로 자름" $A 'BigInt((m[7] ?? "").padEnd(6, "0"))' 'BigInt((m[7] ?? "").padEnd(6, "0").slice(0, 3) + "000")'
m "A10 PUT 200 내용 대조 제거" $A 'if (input && (!sameChangeReason(result, input) || ' 'if (input && (false || '
m "H1 반영 확인 시 미확정 유지" $H 'unresolved: before.unresolved && !reflected && !moved' 'unresolved: before.unresolved && !moved'
m "H2 버전 증가 시에도 미확정 유지" $H 'BigInt(current.sourceVersion) > BigInt(before.request.expectedSourceVersion)' 'false'
m "H3 미확정 중 새 저장 허용" $H '|| before.unresolved && !retry) return null;' ') return null;'
m "H4 재확인이 새 입력 사용" $H 'prepareChangeReason(retry && before.request ? before.request : input)' 'prepareChangeReason(input)'
m "H5 재확인 버전 충돌이 미확정 해제 안 함" $H 'const conflict = error.requestSent && error.code === "WORK_CHANGE_VERSION_CONFLICT";' 'const conflict = false;'
m "H6 재확인 모든 409가 미확정 해제" $H 'error.code === "WORK_CHANGE_VERSION_CONFLICT";' 'error.status === 409;'
m "H7 숨김 이벤트가 차단 안 함" $H '[key, { ...entry, blocked: true }]' '[key, entry]'
m "H8 차단 중에도 결과·본문 반환" $H 'entry.blocked ? { ...entry, current: null, lastSuccess: null, request: null } : entry' 'entry'
m "H9 숨김 시 진행 요청 중단 안 함" $H 'hidden.current = true; cancel();' 'hidden.current = true;'
m "H10 새 저장 실패가 이전 성공 삭제" $H 'publish(key, { ...before, request, saving: false, unresolved:' 'publish(key, { ...before, lastSuccess: null, request, saving: false, unresolved:'
m "H11 변경 번호 보존 확인 제거" $H 'result.changeId !== old.changeId || ' ''
m "H12 저장 응답 버전을 하한만 확인" $H 'BigInt(result.sourceVersion) !== expected + (noChange ? 0n : 1n)' 'BigInt(result.sourceVersion) < expected'
m "H13 같은 회원 조회 성공이 차단 해제 안 함" $H 'current, loading: false, saving: false, blocked: false,' 'current, loading: false, saving: false,'
m "H14 전송 뒤 중단을 미확정으로 표시 안 함" $H 'unresolved: now.unresolved || task.sent,' 'unresolved: now.unresolved,'
m "H15 숨김 상태 저장 허용" $H 'if (memberId === null || role !== "EMPLOYER" || hidden.current ||' 'if (memberId === null || role !== "EMPLOYER" ||'
m "H16 조회 실패가 이전 기록 삭제" $H 'current: error.status === 404 ? null : before.current' 'current: null'
m "P1 배경 inert 제거" $P 'sibling.setAttribute("inert", "");' ''
m "P2 Escape 닫기 제거" $P 'if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); setBase(null); }' ''
m "P3 닫은 뒤 포커스 복원 제거" $P 'if (savedTrigger?.isConnected && !savedTrigger.disabled) savedTrigger.focus(); else if (root?.isConnected) root.focus();' ''
m "P4 사용자 포커스와 무관하게 패널 포커스" $P 'document.activeElement === document.body) panel.current?.focus();' ') panel.current?.focus();'
m "P5 근로자에도 사유 보완 버튼" $P '{editable && entry?.current && <button' '{entry?.current && <button'
m "P6 충돌 중 저장 허용" $P '&& compared && !conflict &&' '&& compared &&'
m "P7 언마운트 시 진행 요청 중단 안 함" $P 'live.current = false; invalidate(); actionsRef.current.cancel(key);' 'live.current = false; invalidate();'
m "P8 Tab 순환 제거" $P 'if (list.length) list[(index + (e.shiftKey ? -1 : 1) + list.length) % list.length].focus(); else element.focus();' ''
m "P9 편집 시작 시 최신 값 대신 빈 설명" $P 'setDetail(result.reasonDetail ?? ""); setCompared(true);' 'setDetail(""); setCompared(true);'
m "W1 근로자 패널 편집 가능" FarmApplicationHistory.tsx 'editable={false}' 'editable'
m "W2 저장 성공 뒤 지원자 상세 재조회 안 함" FarmApplicants.tsx 'onSessionBlocked={e=>onSessionBlocked(new FarmApplicantError(e.message,e.status,e.code,true))} onChanged={()=>{query.refresh();onChanged();}}' 'onSessionBlocked={e=>onSessionBlocked(new FarmApplicantError(e.message,e.status,e.code,true))} onChanged={()=>{}}'
