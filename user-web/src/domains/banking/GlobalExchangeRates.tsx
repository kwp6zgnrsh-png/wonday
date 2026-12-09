import { useEffect, useState } from 'react';
import { BankingApiError, getBankExchangeRates } from './api/bankingApi';
import type { BankExchangeRates } from './api/bankingApi';
import { useBankingSession } from './BankingSessionContext';

export default function GlobalExchangeRates({ english }: { english: boolean }) {
  const bank = useBankingSession();
  const [data, setData] = useState<BankExchangeRates | null>(null);
  const [error, setError] = useState(false);
  const [loading, setLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);
  const expire = bank.expire;
  useEffect(() => {
    const controller = new AbortController();
    void getBankExchangeRates(controller.signal).then(value => {
      if (!controller.signal.aborted) { setData(value); setError(false); }
    }).catch(failure => {
      if (!controller.signal.aborted) {
        setData(null); setError(true);
        if (failure instanceof BankingApiError && failure.status === 401) expire();
      }
    }).finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [attempt, expire]);
  const refresh = () => { setLoading(true); setError(false); setData(null); setAttempt(value => value + 1); };
  return <section className="global-rate-card" aria-label={english ? 'Reference exchange rates' : '참고 환율'} aria-busy={loading}>
    {data && <div className="global-rates">{data.rates.map(rate => {
      const units = rate.currency === 'IDR' ? 100 : 1;
      return <span key={rate.currency}>{rate.currency === 'USD' ? '🇺🇸' : rate.currency === 'IDR' ? '🇮🇩' : '🇵🇭'} {units} {rate.currency} <b>{(rate.krwPerUnit * units).toLocaleString(english ? 'en-US' : 'ko-KR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}</b> KRW</span>;
    })}</div>}
    {loading && <p className="global-rate-meta" role="status">{english ? 'Loading exchange rates…' : '환율 조회 중…'}</p>}
    {error && <p className="global-rate-error" role="alert">{english ? 'Exchange rates are unavailable. Please try again.' : '환율을 불러오지 못했어요. 다시 시도해 주세요.'}</p>}
    <div className="global-rate-meta"><span>{data ? `${data.source} · ${[...new Set(data.rates.map(rate => rate.asOf))].join(' / ')} · ${english ? 'Reference only' : '참고용'}` : 'Frankfurter'}</span><button type="button" disabled={loading} onClick={refresh}>{english ? 'Refresh' : '새로고침'}</button></div>
  </section>;
}
