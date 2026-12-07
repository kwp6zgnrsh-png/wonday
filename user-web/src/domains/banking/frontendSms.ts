export type FrontendSmsChallenge = Readonly<{ phone: string; code: string; expiresAt: number }>;
export type FrontendSmsResult = 'MATCH' | 'MISMATCH' | 'EXPIRED' | 'MISSING';
export const FRONTEND_SMS_DURATION = 180_000;

function secureUint32(): number {
  return crypto.getRandomValues(new Uint32Array(1))[0];
}

// 화면 체험용 코드다. 서버 본인 인증이나 회원가입 권한으로 사용하지 않는다.
export function generateFrontendSmsCode(previous: string | null = null, draw = secureUint32): string {
  const limit = 2 ** 32 - (2 ** 32 % 1_000_000);
  for (;;) {
    const value = draw();
    if (value >= limit) continue;
    const code = String(value % 1_000_000).padStart(6, '0');
    if (code !== previous) return code;
  }
}

export function verifyFrontendSms(challenge: FrontendSmsChallenge | null, input: string, phone: string,
  now = Date.now()): FrontendSmsResult {
  if (!challenge || challenge.phone !== phone) return 'MISSING';
  if (now >= challenge.expiresAt) return 'EXPIRED';
  return /^[0-9]{6}$/.test(input) && input === challenge.code ? 'MATCH' : 'MISMATCH';
}
