import { useCallback, useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { BankingSessionContext } from './BankingSessionContext';
import { bankTransactionEvent, signalBankSession } from './bankSessionEvents';
import { BankingApiError, getBankAccounts, getBankCustomer, loginBankCustomer, logoutBankCustomer } from './api/bankingApi';
import type { BankAccount, BankCustomer, BankLoginCredentials } from './api/bankingApi';

type State = {
  status: 'loading' | 'authenticated' | 'anonymous' | 'error';
  customer: BankCustomer | null; accounts: readonly BankAccount[]; accountsReady: boolean; accountsRefreshing: boolean; error: string;
};
const empty: State = { status: 'anonymous', customer: null, accounts: [], accountsReady: false, accountsRefreshing: false, error: '' };

export default function BankingSessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<State>({ ...empty, status: 'loading' });
  const [accountRef, setAccountRef] = useState('');
  const pending = useRef<AbortController | null>(null);
  const generation = useRef(0);
  const activeCustomer = useRef<string | null>(null);
  const accountPending = useRef<{ controller: AbortController; promise: Promise<void>; again: boolean } | null>(null);
  const expire = useCallback(() => {
    signalBankSession('stop');
    generation.current++;
    pending.current?.abort();
    activeCustomer.current = null; accountPending.current?.controller.abort(); accountPending.current = null;
    setAccountRef('');
    setState({ ...empty, error: '원뱅킹 로그인이 필요해요.' });
  }, []);

  const load = useCallback(async (notify: boolean) => {
    const version = ++generation.current;
    pending.current?.abort();
    activeCustomer.current = null; accountPending.current?.controller.abort(); accountPending.current = null;
    const controller = new AbortController();
    pending.current = controller;
    setState({ ...empty, status: 'loading' });
    let customer: BankCustomer | null = null;
    try {
      customer = await getBankCustomer(controller.signal);
      if (!controller.signal.aborted && generation.current === version) signalBankSession('check');
      const accounts = await getBankAccounts(controller.signal);
      if (controller.signal.aborted || generation.current !== version) return;
      activeCustomer.current = customer.customerRef;
      setState({ status: 'authenticated', customer, accounts, accountsReady: true, accountsRefreshing: false, error: '' });
      setAccountRef(previous => accounts.some(account => account.accountRef === previous && account.currency === 'KRW') ? previous : accounts.find(account => account.currency === 'KRW')?.accountRef ?? '');
    } catch (error) {
      if (controller.signal.aborted || generation.current !== version) return;
      const unauthorized = error instanceof BankingApiError && error.status === 401;
      setAccountRef('');
      setState(unauthorized ? { ...empty, error: notify ? '원뱅킹 로그인이 필요해요.' : '' } :
        { ...empty, status: customer ? 'authenticated' : 'error', customer,
          error: error instanceof Error ? error.message : '원뱅킹 정보를 조회하지 못했어요.' });
    }
  }, []);
  const refresh = useCallback(() => load(true), [load]);
  const refreshAccounts = useCallback((): Promise<void> => {
    const customerRef = activeCustomer.current;
    if (!customerRef) return Promise.resolve();
    if (accountPending.current) { accountPending.current.again = true; return accountPending.current.promise; }
    const version = generation.current;
    const task = { controller: new AbortController(), promise: Promise.resolve(), again: false };
    accountPending.current = task;
    const current = () => !task.controller.signal.aborted && version === generation.current && activeCustomer.current === customerRef && accountPending.current === task;
    setState(previous => ({ ...previous, accountsRefreshing: true, error: '' }));
    task.promise = (async () => {
      do {
        task.again = false;
        try {
          const accounts = await getBankAccounts(task.controller.signal);
          const customer = await getBankCustomer(task.controller.signal);
          if (!current()) return;
          if (customer.customerRef !== customerRef) { expire(); return; }
          setState(previous => ({ ...previous, accounts, accountsReady: true, error: '' }));
          setAccountRef(previous => accounts.some(account => account.accountRef === previous && account.currency === 'KRW') ? previous : accounts.find(account => account.currency === 'KRW')?.accountRef ?? '');
        } catch (error) {
          if (!current()) return;
          if (error instanceof BankingApiError && (error.status === 401 || error.status === 403)) { expire(); return; }
          setState(previous => ({ ...previous, accountsReady: false, error: '계좌 잔액을 갱신하지 못했어요. 계좌 정보를 다시 조회해 주세요.' }));
        }
      } while (current() && task.again);
    })().finally(() => {
      if (accountPending.current === task) {
        accountPending.current = null;
        if (currentWithoutTask()) setState(previous => ({ ...previous, accountsRefreshing: false }));
      }
    });
    function currentWithoutTask() { return !task.controller.signal.aborted && version === generation.current && activeCustomer.current === customerRef; }
    return task.promise;
  }, [expire]);
  const login = useCallback(async (credentials: BankLoginCredentials, signal?: AbortSignal): Promise<boolean> => {
    const version = ++generation.current;
    pending.current?.abort();
    activeCustomer.current = null; accountPending.current?.controller.abort(); accountPending.current = null;
    const controller = new AbortController();
    const abort = () => controller.abort();
    if (signal?.aborted) controller.abort();
    else signal?.addEventListener('abort', abort, { once: true });
    pending.current = controller;
    // 입력 화면을 유지하며 처리하고, 서버의 본인 조회까지 완료해야 성공으로 판단한다.
    signalBankSession('stop');
    setState(empty);
    setAccountRef('');
    let customer: BankCustomer | null = null;
    try {
      await loginBankCustomer(credentials, controller.signal);
      customer = await getBankCustomer(controller.signal);
      if (!controller.signal.aborted && generation.current === version) signalBankSession('check');
      const accounts = await getBankAccounts(controller.signal);
      if (controller.signal.aborted || generation.current !== version) return false;
      activeCustomer.current = customer.customerRef;
      setState({ status: 'authenticated', customer, accounts, accountsReady: true, accountsRefreshing: false, error: '' });
      setAccountRef(accounts[0]?.accountRef ?? '');
      return true;
    } catch (error) {
      if (controller.signal.aborted || generation.current !== version) return false;
      // 본인 확인 후의 계좌 조회 장애와 로그인 실패를 구분한다.
      if (customer && !(error instanceof BankingApiError && error.status === 401)) {
        setState({ ...empty, status: 'authenticated', customer,
          error: error instanceof Error ? error.message : '계좌 정보를 불러오지 못했어요.' });
        return true;
      }
      setState(empty);
      throw error;
    } finally {
      signal?.removeEventListener('abort', abort);
      if (generation.current === version) pending.current = null;
    }
  }, []);
  const logout = useCallback(async () => {
    signalBankSession('stop');
    const version = ++generation.current;
    pending.current?.abort();
    activeCustomer.current = null; accountPending.current?.controller.abort(); accountPending.current = null;
    const controller = new AbortController();
    pending.current = controller;
    // 로그아웃 응답을 기다리는 동안에도 이전 고객의 데이터와 진행 중 조회를 숨긴다.
    setState({ ...empty, status: 'loading' });
    setAccountRef('');
    try {
      await logoutBankCustomer(controller.signal);
      if (!controller.signal.aborted && generation.current === version) setState(empty);
    } catch {
      if (controller.signal.aborted || generation.current !== version) return;
      setState({ ...empty, status: 'error', error: '로그아웃 완료를 확인하지 못했어요. 세션 확인을 다시 시도해 주세요.' });
    }
  }, []);
  useEffect(() => {
    let disposed = false;
    // 마운트가 취소된 화면에서는 초기 요청을 시작하지 않는다.
    queueMicrotask(() => { if (!disposed) void load(false); });
    return () => { disposed = true; pending.current?.abort(); activeCustomer.current = null; accountPending.current?.controller.abort(); accountPending.current = null; };
  }, [load]);
  useEffect(() => {
    const changed = () => { void refreshAccounts(); };
    const visible = () => { if (document.visibilityState !== 'hidden') changed(); };
    window.addEventListener(bankTransactionEvent, changed); window.addEventListener('focus', visible);
    document.addEventListener('visibilitychange', visible);
    return () => { window.removeEventListener(bankTransactionEvent, changed); window.removeEventListener('focus', visible); document.removeEventListener('visibilitychange', visible); };
  }, [refreshAccounts]);

  return <BankingSessionContext.Provider value={{ ...state, accounts: state.accounts.filter(account => account.currency === 'KRW'), usdAccounts: state.accounts.filter(account => account.currency === 'USD'), account: state.accounts.find(account => account.accountRef === accountRef && account.currency === 'KRW') ?? null,
    refresh, refreshAccounts, login, logout, selectAccount: setAccountRef, expire }}>
    {children}
    {state.error && <p className="banking-session-error" role="alert">{state.error}</p>}
  </BankingSessionContext.Provider>;
}
