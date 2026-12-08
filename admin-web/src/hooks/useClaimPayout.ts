import { useCallback, useEffect, useRef, useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminClaimPayout } from "../api/adminPayoutApi";
import type { AdminPayout } from "../api/adminPayoutApi";
import type { ReviewCase } from "../demo/workflow";

// 지급 결과 확인 중(READY·CONFIRMING)인 동안 상세 화면에서만 다시 조회한다.
// 조회는 읽기 전용이며 승인이나 지급 요청을 보내지 않는다.
export const PAYOUT_POLL_MS = 5_000;
// 은행 처리가 오래 걸리면 약 3분 뒤 자동 조회를 멈추고 수동 새로고침으로 넘긴다.
export const PAYOUT_POLL_LIMIT = 36;

export type PayoutView =
  | { kind: "none" }
  | { kind: "before-approval" }
  | { kind: "rejected" }
  | { kind: "loading" }
  | { kind: "missing"; claimPaid: boolean }
  | { kind: "error"; message: string; status: number | null }
  | { kind: "ready"; payout: AdminPayout; auto: "polling" | "paused" | "done" };
export type PayoutState = PayoutView & { claimId: number | null; refreshing: boolean; refresh: () => void };

type Denied = (error: AdminApiError) => void;
type Loaded = { key: string; claimId: number; view: PayoutView };

export function useClaimPayout(item: ReviewCase | undefined, onDenied: Denied, onPaid?: () => void): PayoutState {
  const claimId = item?.serverRecord ? item.claim.id : null;
  const stage = item?.stage;
  const eligible = claimId !== null && (stage === "APPROVED" || stage === "PAID");
  const [attempt, setAttempt] = useState(0);
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const key = `${claimId}:${stage}:${attempt}`;
  // 최신 콜백만 사용하고 콜백 변경으로 조회를 다시 시작하지 않는다.
  const callbacks = useRef({ onDenied, onPaid });
  useEffect(() => { callbacks.current = { onDenied, onPaid }; }, [onDenied, onPaid]);

  useEffect(() => {
    if (!eligible || claimId === null) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    let polls = 0, sawPending = false;
    const run = () => {
      void getAdminClaimPayout(claimId, controller.signal).then(payout => {
        // 다른 접수로 이동·화면 이탈·권한 상실 뒤 도착한 늦은 응답은 버린다.
        if (controller.signal.aborted) return;
        if (payout === null) { setLoaded({ key, claimId, view: { kind: "missing", claimPaid: stage === "PAID" } }); return; }
        const pending = payout.status !== "PAID";
        if (pending) sawPending = true;
        const more = pending && polls < PAYOUT_POLL_LIMIT;
        setLoaded({ key, claimId, view: { kind: "ready", payout, auto: !pending ? "done" : more ? "polling" : "paused" } });
        if (more) { polls += 1; timer = globalThis.setTimeout(run, PAYOUT_POLL_MS); }
        // 이 화면에서 지급 완료로 바뀐 것을 확인했을 때만 접수 상태·이력을 한 번 다시 읽는다.
        else if (!pending && sawPending && stage !== "PAID") callbacks.current.onPaid?.();
      }).catch(failure => {
        if (controller.signal.aborted) return;
        const error = failure instanceof AdminApiError ? failure : new AdminApiError("지급 정보를 확인하지 못했어요. 새로고침해 주세요.");
        if (error.status === 401 || error.status === 403) callbacks.current.onDenied(error);
        // 오류에서는 자동 재조회를 멈추고 수동 새로고침만 허용한다.
        setLoaded({ key, claimId, view: { kind: "error", message: error.message, status: error.status } });
      });
    };
    run();
    return () => { controller.abort(); if (timer !== undefined) globalThis.clearTimeout(timer); };
  }, [eligible, claimId, stage, key]);

  const refresh = useCallback(() => setAttempt(value => value + 1), []);
  let view: PayoutView;
  let refreshing = false;
  if (claimId === null || !item) view = { kind: "none" };
  else if (stage === "REJECTED") view = { kind: "rejected" };
  else if (!eligible) view = { kind: "before-approval" };
  else if (loaded?.key === key) view = loaded.view;
  // 같은 접수를 새로고침하는 동안에는 직전 결과를 유지한다. 다른 접수의 결과는 절대 보여 주지 않는다.
  else if (loaded?.claimId === claimId && loaded.view.kind !== "error") { view = loaded.view; refreshing = true; }
  else view = { kind: "loading" };
  return { ...view, claimId, refreshing, refresh };
}
