import { createContext, useContext } from 'react';
import type { BankAccount, BankCustomer, BankLoginCredentials } from './api/bankingApi';

export type BankingSession = Readonly<{
  status: 'loading' | 'authenticated' | 'anonymous' | 'error';
  customer: BankCustomer | null;
  accounts: readonly BankAccount[];
  usdAccounts?: readonly BankAccount[];
  account: BankAccount | null;
  accountsReady: boolean;
  accountsRefreshing: boolean;
  error: string;
  refresh: () => Promise<void>;
  refreshAccounts: () => Promise<void>;
  login: (credentials: BankLoginCredentials, signal?: AbortSignal) => Promise<boolean>;
  logout: () => Promise<void>;
  selectAccount: (accountRef: string) => void;
  expire: () => void;
}>;
export const BankingSessionContext = createContext<BankingSession | null>(null);
export function useBankingSession(): BankingSession {
  const session = useContext(BankingSessionContext);
  if (!session) throw new Error('BankingSessionProvider가 필요합니다.');
  return session;
}
