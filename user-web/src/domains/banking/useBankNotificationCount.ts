import { useCallback, useEffect, useRef, useState } from 'react';
import { BankingApiError, getBankNotificationUnreadCount } from './api/bankingApi';
import { useBankingSession } from './BankingSessionContext';
import { bankNotificationEvent } from './bankSessionEvents';

export function useBankNotificationCount() {
  const { customer, expire } = useBankingSession();
  const customerRef = customer?.customerRef ?? '';
  const [state, setState] = useState<{ customerRef: string; count: number | null; error: boolean }>({ customerRef: '', count: null, error: false });
  const pending = useRef<AbortController | null>(null);
  const refresh = useCallback(async () => {
    if (!customerRef) return;
    pending.current?.abort();
    const controller = new AbortController(); pending.current = controller;
    try {
      const count = await getBankNotificationUnreadCount(controller.signal);
      if (!controller.signal.aborted) setState({ customerRef, count, error: false });
    } catch (error) {
      if (controller.signal.aborted) return;
      if (error instanceof BankingApiError && error.status === 401) { expire(); return; }
      setState({ customerRef, count: null, error: true });
    }
  }, [customerRef, expire]);
  useEffect(() => {
    let disposed = false;
    queueMicrotask(() => { if (!disposed) void refresh(); });
    const reload = () => { if (document.visibilityState !== 'hidden') void refresh(); };
    window.addEventListener(bankNotificationEvent, reload);
    window.addEventListener('focus', reload);
    document.addEventListener('visibilitychange', reload);
    return () => {
      disposed = true;
      pending.current?.abort();
      window.removeEventListener(bankNotificationEvent, reload);
      window.removeEventListener('focus', reload);
      document.removeEventListener('visibilitychange', reload);
    };
  }, [refresh]);
  return { count: state.customerRef === customerRef ? state.count : null,
    error: state.customerRef === customerRef && state.error, refresh };
}
