import { useEffect, useState } from "react";

type QueryState<T> = { status: "loading"; data: null; error: null } |
  { status: "success"; data: T; error: null } | { status: "error"; data: null; error: string };

// 재시도마다 이전 요청을 정리한다. 목록·상세를 닫은 뒤 도착한 응답은 화면에 반영하지 않는다.
export function useInsuranceProductQuery<T>(load: (signal: AbortSignal) => Promise<T>) {
  const [state, setState] = useState<QueryState<T>>({ status: "loading", data: null, error: null });
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ status: "success", data, error: null });
    }).catch(error => {
      if (!controller.signal.aborted) setState({ status: "error", data: null,
        error: error instanceof Error ? error.message : "상품을 불러오지 못했어요. 다시 시도해 주세요." });
    });
    return () => controller.abort();
  }, [load, attempt]);
  function retry() {
    setState({ status: "loading", data: null, error: null });
    setAttempt(previous => previous + 1);
  }
  return { ...state, retry };
}
