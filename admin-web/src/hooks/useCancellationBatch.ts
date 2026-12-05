import { useEffect, useMemo, useRef, useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { runCancellationBatch } from "../api/adminCancellationBatchApi";
import type { CancellationBatch } from "../api/adminCancellationBatchApi";

type View = { owner: object; phase: "idle" | "running" | "done" | "error" | "unknown"; result?: CancellationBatch; error?: string };
export function useCancellationBatch(date: string, adminId: number, onDenied: (error: AdminApiError) => void) {
  const owner = useMemo(() => ({ date, adminId, onDenied }), [date, adminId, onDenied]);
  const [view, setView] = useState<View>({ owner, phase: "idle" });
  const action = useRef<(() => void) | null>(null);
  useEffect(() => {
    const scope = new AbortController(); let busy = false;
    const update = (value: Omit<View, "owner">) => { if (!scope.signal.aborted) setView({ owner, ...value }); };
    async function run() {
      if (busy || scope.signal.aborted) return;
      busy = true; let posted = false; update({ phase: "running" });
      try { const result = await runCancellationBatch(date, adminId, scope.signal, () => { posted = true; }); update({ phase: "done", result }); }
      catch (error) {
        if (scope.signal.aborted) return;
        if (error instanceof AdminApiError && (error.status === 401 || error.status === 403)) onDenied(error);
        else {
          const unknown = posted && (!(error instanceof AdminApiError) || error.status === null || error.status >= 500);
          update({ phase: unknown ? "unknown" : "error", error: unknown
            ? "실행 결과를 확인하지 못했어요. 이미 접수됐을 수 있으니 보상 심사 내역을 확인한 뒤 다시 실행해 주세요."
            : error instanceof AdminApiError ? error.message : "취소 수집·접수 요청을 확인하지 못했어요." });
        }
      } finally { busy = false; }
    }
    action.current = () => { void run(); };
    return () => { scope.abort(); action.current = null; };
  }, [date, adminId, onDenied, owner]);
  const current: View = view.owner === owner ? view : { owner, phase: "idle" };
  return { ...current, run: () => action.current?.() };
}
