import { useCallback, useEffect, useRef, useState } from 'react';
import { BankingApiError, getBankHoneyBalance } from './api/bankingApi';
import { useBankingSession } from './BankingSessionContext';
import { bankHoneyEvent, bankTransactionEvent } from './bankSessionEvents';

export function useBankHoneyBalance() {
  const { customer, expire } = useBankingSession();
  const owner = customer?.customerRef ?? '';
  const [state, setState] = useState<{ owner: string; balance: number | null; loading: boolean; error: string }>({ owner: '', balance: null, loading: false, error: '' });
  const pending = useRef<AbortController | null>(null);
  const refresh = useCallback(async () => {
    if (!owner) return;
    pending.current?.abort();
    const controller = new AbortController(); pending.current = controller;
    setState({ owner, balance: null, loading: true, error: '' });
    try {
      const balance = await getBankHoneyBalance(owner, controller.signal);
      if (!controller.signal.aborted) setState({ owner, balance, loading: false, error: '' });
    } catch (error) {
      if (controller.signal.aborted) return;
      if (error instanceof BankingApiError && (error.status === 401 || error.code === 'BANK_CUSTOMER_CHANGED')) { expire(); return; }
      setState({ owner, balance: null, loading: false, error: error instanceof Error ? error.message : '꿀머니 잔액을 조회하지 못했어요.' });
    } finally { if (pending.current === controller) pending.current = null; }
  }, [owner, expire]);
  useEffect(() => {
    let disposed = false;
    queueMicrotask(() => { if (!disposed) void refresh(); });
    const reload = () => { if (document.visibilityState !== 'hidden') void refresh(); };
    window.addEventListener('focus', reload);
    window.addEventListener(bankHoneyEvent, reload);
    window.addEventListener(bankTransactionEvent, reload);
    document.addEventListener('visibilitychange', reload);
    return () => {
      disposed = true; pending.current?.abort();
      window.removeEventListener('focus', reload);
      window.removeEventListener(bankHoneyEvent, reload);
      window.removeEventListener(bankTransactionEvent, reload);
      document.removeEventListener('visibilitychange', reload);
    };
  }, [refresh]);
  return { balance: state.owner === owner && owner ? state.balance : null,
    loading: !!owner && (state.owner !== owner || state.loading), error: state.owner === owner ? state.error : '', refresh };
}
