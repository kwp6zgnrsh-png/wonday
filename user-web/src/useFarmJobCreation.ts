import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createFarmPosting, FarmJobCreateError } from "./farmJobCreateApi";
import type { PostingDraft, PostingReceipt } from "./farmJobCreateModel";

type Phase = "editing" | "submitting" | "success" | "unknown" | "blocked";
export function useFarmJobCreation(memberId: number | null, active: boolean) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const pending = useRef<{ owner: typeof owner; controller: AbortController; sent: boolean } | null>(null);
  const hidden = useRef(false);
  // 입력·응답 대신 미확정 안내만 회원 ID별 메모리에 보존한다. 재인증의 일시 null로 해제하지 않는다.
  const [uncertain, setUncertain] = useState<Record<number, FarmJobCreateError>>({});
  const remember = useCallback((member: number | null, error: FarmJobCreateError) => {
    if (member !== null) setUncertain(previous => ({ ...previous, [member]: error }));
  }, []);
  const [state, setState] = useState<{ owner: typeof owner; phase: Phase; result: PostingReceipt | null; error: FarmJobCreateError | null } | null>(null);
  useEffect(() => {
    const cancel = (hide: boolean) => {
      const task = pending.current;
      if (task?.owner === owner) {
        pending.current = null; task.controller.abort();
        if (task.sent) remember(task.owner.memberId, new FarmJobCreateError("등록 요청이 이미 전송됐을 수 있어요. 다시 등록하지 말고 내 공고에서 먼저 확인해 주세요.", null, true));
        setState({ owner, phase: task.sent ? "unknown" : "editing", result: null, error: new FarmJobCreateError(task.sent
          ? "등록 요청이 이미 전송됐을 수 있어요. 다시 등록하지 말고 내 공고에서 결과를 확인해 주세요."
          : "등록 전처리가 중단됐어요. 로그인 상태와 입력 내용을 확인해 주세요.", null, task.sent) });
      }
      if (hide) hidden.current = true;
    };
    const hide = () => cancel(true);
    const show = (event: PageTransitionEvent) => {
      if (!event.persisted) return;
      hidden.current = false;
      setState(previous => previous?.owner === owner && previous.phase === "unknown" ? previous :
        { owner, phase: "blocked", result: null, error: new FarmJobCreateError("복원된 화면의 로그인 상태를 다시 확인해 주세요.", null, false, true) });
    };
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", show);
    return () => { cancel(false); window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", show); };
  }, [owner, active, remember]);
  const visible = state?.owner === owner ? state : null;
  const pendingOutcome = memberId === null ? null : uncertain[memberId] ?? null;
  const phase = pendingOutcome ? "unknown" : visible?.phase ?? "editing";
  async function submit(draft: PostingDraft) {
    if (!active || owner.memberId === null || hidden.current || pending.current || phase !== "editing") return false;
    const task = { owner, controller: new AbortController(), sent: false };
    pending.current = task;
    setState({ owner, phase: "submitting", result: null, error: null });
    try {
      const result = await createFarmPosting(owner.memberId, draft, task.controller.signal, () => { task.sent = true; });
      if (pending.current !== task || task.controller.signal.aborted) return false;
      setState({ owner, phase: "success", result, error: null });
      return true;
    } catch (error) {
      if (pending.current !== task || task.controller.signal.aborted) return false;
      const failure = error instanceof FarmJobCreateError ? error : new FarmJobCreateError("등록 처리를 확인하지 못했어요.", null, task.sent);
      const problem = failure.outcomeUnknown ? new FarmJobCreateError("등록 결과를 확인하지 못했어요. 다시 등록하지 말고 내 공고에서 먼저 확인해 주세요.", failure.status, true, failure.sessionChanged) : failure;
      if (problem.outcomeUnknown) remember(task.owner.memberId, problem);
      setState({ owner, phase: problem.outcomeUnknown ? "unknown" : problem.sessionChanged ? "blocked" : "editing", result: null, error: problem });
      return false;
    } finally { if (pending.current === task) pending.current = null; }
  }
  return { phase, result: pendingOutcome ? null : visible?.result ?? null, error: pendingOutcome ?? visible?.error ?? null, submit,
    reset: () => { if (active && !hidden.current && !pending.current && phase === "success") setState({ owner, phase: "editing", result: null, error: null }); } };
}
export type FarmJobCreation = ReturnType<typeof useFarmJobCreation>;
