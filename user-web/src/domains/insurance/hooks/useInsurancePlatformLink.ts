import { useEffect, useRef, useState } from "react";
import { getPlatformLink, PlatformLinkError, registerPlatformLink } from "../api/insurancePlatformLinkApi";
import type { PlatformLinkInput, PlatformLinkStatus } from "../api/insurancePlatformLinkApi";

type State = { status: "loading" | "error" | "ready"; data: PlatformLinkStatus | null; busy: boolean; error: PlatformLinkError | null };
const initial: State = { status: "loading", data: null, busy: true, error: null };
const failure = (error: unknown) => error instanceof PlatformLinkError ? error : new PlatformLinkError("연동을 확인하지 못했어요. 다시 시도해 주세요.");

export function useInsurancePlatformLink(onStatus: (status: PlatformLinkStatus | null) => void, onSessionExpired?: () => void) {
  const [state, setState] = useState<State>(initial);
  const [attempt, setAttempt] = useState(0);
  const active = useRef(false);
  const sequence = useRef(0);
  const operation = useRef(true);
  const pending = useRef<AbortController | null>(null);
  const report = useRef(onStatus);
  const expired = useRef(onSessionExpired);
  useEffect(() => { expired.current = onSessionExpired; }, [onSessionExpired]);
  useEffect(() => { report.current = onStatus; }, [onStatus]);
  useEffect(() => {
    active.current = true;
    const version = ++sequence.current;
    const controller = new AbortController(); pending.current = controller; operation.current = true;
    void getPlatformLink(controller.signal).then(data => {
      if (!active.current || sequence.current !== version) return;
      setState({ status: "ready", data, busy: false, error: null }); report.current(data);
    }).catch(error => {
      if (!active.current || sequence.current !== version) return;
      if (failure(error).status === 401) expired.current?.();
      setState({ status: "error", data: null, busy: false, error: failure(error) }); report.current(null);
    }).finally(() => { if (sequence.current === version) { operation.current = false; pending.current = null; } });
    return () => { active.current = false; pending.current?.abort(); pending.current = null; };
  }, [attempt]);

  function refresh() {
    if (!active.current || operation.current) return;
    operation.current = true; setState(initial); report.current(null); setAttempt(value => value + 1);
  }
  async function submit(input: PlatformLinkInput): Promise<PlatformLinkStatus | null> {
    if (!active.current || operation.current || state.status !== "ready" || state.error?.code === "CONSENT_VERSION_MISMATCH") return null;
    operation.current = true;
    const version = ++sequence.current;
    const controller = new AbortController(); pending.current = controller;
    setState(previous => ({ ...previous, busy: true, error: null }));
    try {
      const data = await registerPlatformLink(input, controller.signal);
      if (!active.current || sequence.current !== version) return null;
      setState({ status: "ready", data, busy: false, error: null }); report.current(data); return data;
    } catch (error) {
      if (active.current && sequence.current === version) {
        if (failure(error).status === 401) expired.current?.();
        setState(previous => ({ ...previous, busy: false, error: failure(error) })); report.current(null);
      }
      return null;
    } finally { if (sequence.current === version) { operation.current = false; pending.current = null; } }
  }
  return { ...state, refresh, submit };
}
