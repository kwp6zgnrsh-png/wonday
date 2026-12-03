import { useEffect, useMemo, useRef, useState } from "react";
import { FarmSalaryAccountError, getSalaryAccount, removeSalaryAccount, replaceSalaryAccount } from "../api/farmSalaryAccountApi";
import type { SalaryAccountInput, SalaryAccountState } from "../api/farmSalaryAccountApi";

const failure = (error: unknown) => error instanceof FarmSalaryAccountError ? error : new FarmSalaryAccountError("계좌 정보를 확인하지 못했어요. 다시 조회해 주세요.");
export function useFarmSalaryAccount(memberId: number) {
  const [revision, setRevision] = useState(0);
  const owner = useMemo(() => ({ memberId, revision }), [memberId, revision]);
  type State = { owner: typeof owner; account: SalaryAccountState | null; phase: "ready" | "saving" | "removing" | "blocked" | "error";
    error: FarmSalaryAccountError | null; notice: string; needsRefresh: boolean; sessionBlocked: boolean };
  type Task = { owner: typeof owner; controller: AbortController };
  const [state, setState] = useState<State | null>(null);
  const pending = useRef<Task | null>(null);
  const pageHidden = useRef(false);
  useEffect(() => {
    const current = { owner, controller: new AbortController() };
    const hide = () => {
      pageHidden.current = true;
      current.controller.abort();
      // 중단을 무시한 늦은 응답도 현재 작업으로 인정하지 않는다.
      if (pending.current?.owner === owner) {
        pending.current.controller.abort();
        pending.current = null;
      }
    };
    const restore = (event: PageTransitionEvent) => {
      if (!event.persisted) return;
      pageHidden.current = false;
      if (pending.current?.owner === owner) {
        pending.current.controller.abort();
        pending.current = null;
      }
      // 중단된 작업의 finally나 busy 상태와 무관하게 최신 GET을 예약한다.
      setRevision(value => value + 1);
    };
    window.addEventListener("pagehide", hide);
    window.addEventListener("pageshow", restore);
    if (!pageHidden.current) {
      pending.current = current;
      void getSalaryAccount(owner.memberId, current.controller.signal).then(account => {
        if (!current.controller.signal.aborted && pending.current === current) setState({ owner, account, phase: "ready", error: null, notice: "", needsRefresh: false, sessionBlocked: false });
      }).catch(error => {
        if (!current.controller.signal.aborted && pending.current === current) {
          const problem = failure(error);
          setState({ owner, account: null, phase: "error", error: problem, notice: "", needsRefresh: true, sessionBlocked: problem.sessionChanged });
        }
      }).finally(() => { if (pending.current === current) pending.current = null; });
    }
    return () => {
      window.removeEventListener("pagehide", hide);
      window.removeEventListener("pageshow", restore);
      current.controller.abort();
      if (pending.current?.owner === owner) { pending.current.controller.abort(); pending.current = null; }
    };
  }, [owner]);
  const visible = state?.owner === owner ? state : null;
  const busy = !visible || visible.phase === "saving" || visible.phase === "removing";
  async function change(input: SalaryAccountInput | null, beforeSend?: () => void) {
    if (pageHidden.current || !visible?.account || visible.needsRefresh || visible.sessionBlocked || pending.current?.owner === owner) return false;
    const previous = visible;
    const current = { owner, controller: new AbortController() };
    pending.current = current;
    setState({ ...previous, phase: input ? "saving" : "removing", error: null, notice: "" });
    let removed = false;
    try {
      let account: SalaryAccountState;
      if (input) account = await replaceSalaryAccount(owner.memberId, input, previous.account!.version, current.controller.signal, beforeSend);
      else {
        await removeSalaryAccount(owner.memberId, previous.account!.version, current.controller.signal);
        removed = true;
        account = await getSalaryAccount(owner.memberId, current.controller.signal);
      }
      if (current.controller.signal.aborted || pending.current !== current) return false;
      setState({ owner, account, phase: "ready", error: null, needsRefresh: false, sessionBlocked: false,
        notice: input ? "급여 계좌를 저장했어요." : "계좌 해제 요청이 처리됐어요. 아래는 다시 조회한 최신 상태예요." });
      return true;
    } catch (error) {
      if (current.controller.signal.aborted || pending.current !== current) return false;
      const problem = failure(error);
      const blocked = removed || problem.operationCompleted || problem.outcomeUnknown || problem.status === 409 || problem.sessionChanged;
      setState({ ...previous, account: problem.sessionChanged || removed ? null : previous.account,
        phase: blocked ? "blocked" : "ready", error: problem, needsRefresh: blocked, sessionBlocked: problem.sessionChanged,
        notice: removed || problem.operationCompleted && input === null
          ? "계좌 해제 성공 응답을 받았지만 최신 상태는 확인하지 못했어요. 다시 조회해 주세요."
          : problem.operationCompleted ? "저장 처리 응답을 받았지만 결과를 검증하지 못했어요. 최신 계좌를 조회해 주세요." : "" });
      return false;
    } finally { if (pending.current === current) pending.current = null; }
  }
  function refresh() {
    if (pageHidden.current || pending.current?.owner === owner) return false;
    setRevision(value => value + 1); return true;
  }
  return { account: visible?.sessionBlocked ? null : visible?.account ?? null, phase: visible?.phase ?? "loading",
    loading: visible === null, busy, error: visible?.error ?? null, notice: visible?.notice ?? "",
    needsRefresh: visible?.needsRefresh ?? true, sessionBlocked: visible?.sessionBlocked ?? false,
    refresh, save: (input: SalaryAccountInput, beforeSend?: () => void) => change(input, beforeSend), remove: () => change(null) };
}
