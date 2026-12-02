import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createFarmPosting, FarmJobCreateError } from "../api/farmJobCreateApi";
import { getEmployerPostings } from "../api/farmEmployerJobApi";
import type { EmployerPosting } from "../api/farmEmployerJobApi";
import type { PostingDraft, PostingReceipt } from "../model/farmJobCreateModel";

function matchesRequest(posting: EmployerPosting, draft: PostingDraft) {
  const keys = ["title","description","cropCode","workGroupId","workLocation","headcount","dailyWage","latitude","longitude"] as const;
  const local = (value: string | null) => value?.replace(/\.0+$/, "") ?? null;
  return posting.workTypeCode===null && keys.every(key=>posting[key]===draft[key]) && ["GMT+9","Asia/Seoul"].includes(posting.timeZone ?? "") &&
    posting.schedules.length===draft.schedules.length && draft.schedules.every(row=>{
      const saved=posting.schedules.find(x=>x.workDate===row.workDate);
      return saved && (["plannedStartAt","plannedEndAt","breakStartAt","breakEndAt"] as const).every(key=>local(saved[key])===local(row[key]));
    });
}
type UnknownRequest = { error: FarmJobCreateError; requestId: number; draft: PostingDraft };
type Phase = "editing" | "submitting" | "success" | "unknown" | "blocked";
export function useFarmJobCreation(memberId: number | null, active: boolean) {
  const owner = useMemo(() => ({ memberId }), [memberId]);
  const pending = useRef<{ owner: typeof owner; controller: AbortController; sent: boolean; requestId: number; draft: PostingDraft } | null>(null);
  const hidden = useRef(false), nextRequest = useRef(0);
  const recovery = useRef<AbortController|null>(null);
  const [recovering,setRecovering]=useState(false),[recoveryError,setRecoveryError]=useState<string|null>(null);
  // 비교용 스냅샷은 회원·요청별 메모리에만 보존한다. 단순 조회·재인증으로 해제하지 않는다.
  const [uncertain, setUncertain] = useState<Record<number, UnknownRequest>>({});
  const remember = useCallback((member: number | null, error: FarmJobCreateError, requestId: number, draft: PostingDraft) => {
    if (member !== null) setUncertain(previous => ({ ...previous, [member]: {error,requestId,draft} }));
  }, []);
  const [state, setState] = useState<{ owner: typeof owner; phase: Phase; result: PostingReceipt | null; error: FarmJobCreateError | null } | null>(null);
  useEffect(() => {
    const cancel = (hide: boolean) => {
      recovery.current?.abort(); recovery.current=null; setRecovering(false); setRecoveryError(null);
      const task = pending.current;
      if (task?.owner === owner) {
        pending.current = null; task.controller.abort();
        if (task.sent) remember(task.owner.memberId, new FarmJobCreateError("등록 요청이 이미 전송됐을 수 있어요. 다시 등록하지 말고 내 공고에서 먼저 확인해 주세요.", null, true), task.requestId, task.draft);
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
    const task = { owner, controller: new AbortController(), sent: false, requestId: ++nextRequest.current, draft: JSON.parse(JSON.stringify(draft)) as PostingDraft };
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
      if (problem.outcomeUnknown) remember(task.owner.memberId, problem, task.requestId, task.draft);
      setState({ owner, phase: problem.outcomeUnknown ? "unknown" : problem.sessionChanged ? "blocked" : "editing", result: null, error: problem });
      return false;
    } finally { if (pending.current === task) pending.current = null; }
  }
  async function confirmRecovered(postingId: number, requestId: number) {
    if (!active || hidden.current || memberId===null || !pendingOutcome || pendingOutcome.requestId!==requestId ||
        pending.current || recovery.current || !Number.isSafeInteger(postingId) || postingId<=0) return false;
    const controller=new AbortController(); recovery.current=controller; setRecovering(true); setRecoveryError(null);
    try {
      const data=await getEmployerPostings(memberId,controller.signal);
      if (controller.signal.aborted || recovery.current!==controller) return false;
      const posting=data.jobPostings.find(x=>x.jobPostingId===postingId);
      if (!posting || !matchesRequest(posting,pendingOutcome.draft)) {
        setRecoveryError("해당 공고가 최초 등록 요청과 일치하지 않아요. 내 공고의 내용과 번호를 다시 확인해 주세요."); return false;
      }
      setUncertain(previous=>{
        if(previous[memberId]?.requestId!==requestId)return previous;
        const next={...previous}; delete next[memberId]; return next;
      });
      setState({owner,phase:"editing",result:null,error:null});
      return true;
    } catch {
      if(!controller.signal.aborted)setRecoveryError("등록 결과를 확인하지 못했어요. 차단은 유지돼요. 로그인과 내 공고를 확인한 뒤 다시 시도해 주세요.");
      return false;
    } finally {if(recovery.current===controller){recovery.current=null;setRecovering(false);}}
  }
  return { recoveryRequestId: pendingOutcome?.requestId ?? null, recovering, recoveryError, confirmRecovered,
    phase, result: pendingOutcome ? null : visible?.result ?? null, error: pendingOutcome?.error ?? visible?.error ?? null, submit,
    reset: () => { if (active && !hidden.current && !pending.current && phase === "success") setState({ owner, phase: "editing", result: null, error: null }); } };
}
export type FarmJobCreation = ReturnType<typeof useFarmJobCreation>;
