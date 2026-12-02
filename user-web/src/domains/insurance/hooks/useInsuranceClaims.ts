import { useEffect, useState } from "react";
import { getInsuranceClaims, InsuranceClaimError } from "../api/insuranceClaimApi";
import type { InsuranceClaim } from "../api/insuranceClaimApi";

export type InsuranceClaimsState = { status: "idle"; data: null; error: null } | { status: "loading"; data: null; error: null } |
  { status: "ready"; data: InsuranceClaim[]; error: null } | { status: "error"; data: null; error: InsuranceClaimError };
export type InsuranceClaimsQuery = InsuranceClaimsState & { refresh: () => void };

export function useInsuranceClaims(memberId: number | null, view: "home" | "history" | null, onSessionExpired?: () => void): InsuranceClaimsQuery {
  const [attempt, setAttempt] = useState(0);
  const key = memberId !== null && view !== null ? `${memberId}:${view}:${attempt}` : null;
  const [saved, setSaved] = useState<{ key: string; value: InsuranceClaimsState } | null>(null);
  useEffect(() => {
    if (key === null) return;
    const controller = new AbortController();
    void getInsuranceClaims(controller.signal).then(data => {
      if (!controller.signal.aborted) setSaved({ key, value: { status: "ready", data, error: null } });
    }).catch(error => {
      if (!controller.signal.aborted && error instanceof InsuranceClaimError && (error.status === 401 || error.status === 403)) {
        onSessionExpired?.();
      }
      if (!controller.signal.aborted) setSaved({ key, value: { status: "error", data: null,
        error: error instanceof InsuranceClaimError ? error : new InsuranceClaimError("보상 내역을 확인하지 못했어요.") } });
    });
    return () => {
      controller.abort();
      setSaved(previous => previous?.key === key ? null : previous);
    };
  }, [key, onSessionExpired]);
  // 회원·화면 변경 시 이전 결과를 폐기하고 새 조회가 끝날 때까지 로딩을 표시한다.
  const state: InsuranceClaimsState = key === null ? { status: "idle", data: null, error: null } : saved?.key === key ? saved.value : { status: "loading", data: null, error: null };
  return { ...state, refresh: () => setAttempt(value => value + 1) };
}
