import { useCallback, useEffect, useRef, useState } from 'react';
import type { FarmRole } from '../api/farmAuthApi';
import { FarmBankingConnectionError, getFarmBankingConnection } from '../api/farmBankingConnectionApi';
import type { FarmBankingConnection } from '../api/farmBankingConnectionApi';

export function useFarmBankingConnection(memberId: number, role: FarmRole) {
  const owner = `${memberId}:${role}`;
  const [state, setState] = useState<{ owner: string; data: FarmBankingConnection | null; loading: boolean; error: FarmBankingConnectionError | null } | null>(null);
  const pending = useRef<AbortController | null>(null);
  const hidden = useRef(false);
  const refresh = useCallback(async () => {
    if (hidden.current) return;
    pending.current?.abort(); const controller = new AbortController(); pending.current = controller;
    setState({ owner, data: null, loading: true, error: null });
    try {
      const data = await getFarmBankingConnection(memberId, role, controller.signal);
      if (!controller.signal.aborted && pending.current === controller) setState({ owner, data, loading: false, error: null });
    } catch (error) {
      if (!controller.signal.aborted && pending.current === controller) setState({ owner, data: null, loading: false,
        error: error instanceof FarmBankingConnectionError ? error : new FarmBankingConnectionError() });
    } finally { if (pending.current === controller) pending.current = null; }
  }, [memberId, role, owner]);
  useEffect(() => {
    let disposed = false;
    hidden.current = document.visibilityState === 'hidden';
    queueMicrotask(() => { if (!disposed) void refresh(); });
    const hide = () => { hidden.current = true; pending.current?.abort(); pending.current = null; setState(null); };
    const show = () => { if (document.visibilityState !== 'hidden') { hidden.current = false; void refresh(); } };
    const visibility = () => { if (document.visibilityState === 'hidden') hide(); else show(); };
    window.addEventListener('blur', hide); window.addEventListener('focus', show);
    window.addEventListener('pagehide', hide); window.addEventListener('pageshow', show);
    document.addEventListener('visibilitychange', visibility);
    return () => {
      disposed = true; pending.current?.abort();
      window.removeEventListener('blur', hide); window.removeEventListener('focus', show);
      window.removeEventListener('pagehide', hide); window.removeEventListener('pageshow', show);
      document.removeEventListener('visibilitychange', visibility);
    };
  }, [refresh]);
  const visible = state?.owner === owner ? state : null;
  return { data: visible?.data ?? null, loading: visible?.loading ?? true, error: visible?.error ?? null, refresh };
}
