import { useCallback, useEffect, useRef, useState } from 'react';
import { FRONTEND_SMS_DURATION, generateFrontendSmsCode, verifyFrontendSms } from './frontendSms';
import type { FrontendSmsChallenge } from './frontendSms';

export function useFrontendSms() {
  const [challenge, setChallenge] = useState<FrontendSmsChallenge | null>(null);
  const [now, setNow] = useState(Date.now);
  const [noticePhase, setNoticePhase] = useState<'hidden' | 'visible' | 'leaving'>('hidden');
  const previous = useRef<string | null>(null);
  const request = useCallback((phone: string) => {
    if (!/^\d{10,11}$/.test(phone)) return false;
    const issuedAt = Date.now();
    const code = generateFrontendSmsCode(previous.current);
    previous.current = code;
    setChallenge({ phone, code, expiresAt: issuedAt + FRONTEND_SMS_DURATION });
    setNow(issuedAt); setNoticePhase('hidden');
    return true;
  }, []);
  const reset = useCallback(() => { setChallenge(null); setNoticePhase('hidden'); }, []);
  const dismiss = useCallback(() => setNoticePhase('leaving'), []);
  const extend = () => {
    const current = Date.now();
    if (!challenge || current >= challenge.expiresAt) return false;
    setChallenge({ ...challenge, expiresAt: current + FRONTEND_SMS_DURATION });
    setNow(current);
    return true;
  };
  useEffect(() => {
    if (!challenge) return;
    const timer = globalThis.setInterval(() => setNow(Date.now()), 1000);
    return () => globalThis.clearInterval(timer);
  }, [challenge]);
  const code = challenge?.code;
  useEffect(() => {
    if (!code) return;
    const timer = globalThis.setTimeout(() => setNoticePhase('visible'), 1000);
    return () => globalThis.clearTimeout(timer);
  }, [code]);
  useEffect(() => {
    if (noticePhase === 'hidden' || !code) return;
    const timer = globalThis.setTimeout(
      () => setNoticePhase(noticePhase === 'visible' ? 'leaving' : 'hidden'),
      noticePhase === 'visible' ? 3000 : 350,
    );
    return () => globalThis.clearTimeout(timer);
  }, [noticePhase, code]);

  return { challenge, noticeOpen: noticePhase !== 'hidden', noticeClosing: noticePhase === 'leaving', request, reset, dismiss, extend,
    remaining: challenge ? Math.max(0, Math.ceil((challenge.expiresAt - now) / 1000)) : 0,
    verify: (input: string, phone: string) => verifyFrontendSms(challenge, input, phone),
  };
}
