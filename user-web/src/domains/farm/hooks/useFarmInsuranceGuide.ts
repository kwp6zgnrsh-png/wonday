import { useCallback, useEffect, useMemo, useState } from "react";
import { getFarmInsuranceStatus } from "../api/farmInsuranceStatusApi";
import type { FarmInsuranceStatus } from "../api/farmInsuranceStatusApi";

export function useFarmInsuranceGuide(memberId: number | null, contextKey: string) {
  const owner = useMemo(() => ({ memberId, contextKey }), [memberId, contextKey]);
  type Request = { owner: typeof owner };
  const [request, setRequest] = useState<Request | null>(null);
  const [result, setResult] = useState<{ request: Request; status: FarmInsuranceStatus | "ERROR" } | null>(null);
  useEffect(() => {
    if (!request || request.owner !== owner || owner.memberId === null) return;
    const controller = new AbortController();
    void getFarmInsuranceStatus(owner.memberId, controller.signal).then(status => {
      if (!controller.signal.aborted) setResult({ request, status });
    }).catch(() => {
      if (!controller.signal.aborted) setResult({ request, status: "ERROR" });
    });
    return () => controller.abort();
  }, [owner, request]);
  const visible = request?.owner === owner && result?.request === request ? result : null;
  const begin = useCallback(() => {
    if (owner.memberId !== null) setRequest({ owner });
  }, [owner]);
  const dismiss = useCallback(() => setRequest(null), []);
  const notice = visible?.status === "LINK_REQUIRED"
    ? "지원은 완료됐어요. 보험 가입 여부를 확인하려면 보험 앱에서 농업 계정 연결 상태를 확인해 주세요."
    : visible?.status === "ERROR"
      ? "지원은 완료됐어요. 보험 가입 여부는 확인하지 못했어요. 보험 앱에서 확인해 주세요."
      : request?.owner === owner && !visible ? "지원은 완료됐어요. 보험 가입 상태를 확인하고 있어요." : "";
  // 계정 미연결은 미가입 확정과 다르지만 보험 앱에서 연결·가입을 확인할 안내가 필요하다.
  return { begin, dismiss, showGuide: visible?.status === "NOT_INSURED" || visible?.status === "LINK_REQUIRED", notice,
    status: visible?.status ?? null };
}
