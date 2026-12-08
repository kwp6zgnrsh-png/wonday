import { installFetch, json, WORKER } from './farm-login-support.mjs';
export const bankRef = n => `71000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
export const bankTime = '2026-12-08T12:00:00+09:00';
export const noBankLink = () => ({ linked: false, linkId: null, verifiedAccountRef: null, linkedAt: null, lastVerifiedAt: null });
export const noVerification = () => ({ exists: false, requestRef: null, status: null, verificationRef: null, requestedAt: null, expiresAt: null });
export const noBankAccount = (role = 'WORKER') => ({ configured: false, expired: false, purpose: role === 'EMPLOYER' ? 'SALARY_PAYMENT' : 'SALARY_RECEIVE', version: 0, accountRef: null, grantRef: null, consentVersion: null, expiresAt: null, verifiedAt: null });
export const bankLink = () => ({ linked: true, linkId: 1, verifiedAccountRef: bankRef(1), linkedAt: bankTime, lastVerifiedAt: bankTime });
export const bankAccount = (role = 'WORKER', extra = {}) => ({ ...noBankAccount(role), configured: true, version: 1, accountRef: bankRef(1), grantRef: bankRef(2), consentVersion: 'v1', verifiedAt: bankTime, ...extra });
export const bankVerification = (extra = {}) => ({ exists: true, requestRef: bankRef(3), status: 'PENDING', verificationRef: bankRef(4), requestedAt: bankTime, expiresAt: new Date(Date.now() + 60000).toISOString(), ...extra });
export function bankingFixture(member = WORKER) {
  const fx = installFetch(); let currentMember = member;
  const data = { link: noBankLink(), verification: noVerification(), account: noBankAccount(member.role) };
  fx.always('GET', '/api/farm/auth/me', () => json(currentMember ? 200 : 401, currentMember ?? {}));
  fx.always('GET', '/api/farm/me/banking/member-link', () => json(200, data.link));
  fx.always('GET', '/api/farm/me/banking/one-won-verifications/current', () => json(200, data.verification));
  fx.always('GET', '/api/farm/me/banking/salary-account', () => json(200, data.account));
  return { fx, data, member(value) { currentMember = value; } };
}
