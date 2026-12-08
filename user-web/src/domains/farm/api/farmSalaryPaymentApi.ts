import { getFarmMe } from './farmAuthApi';
import type { FarmRole } from './farmAuthApi';

export type FarmSalaryPayment = {
  paymentId: number; workAssignmentId: number; amount: number; currency: 'KRW';
  status: 'READY' | 'CONFIRMING' | 'PAID'; workCompletedAt: string; requestedAt: string | null; paidAt: string | null;
};
export class FarmSalaryPaymentError extends Error {
  readonly status: number | null;
  constructor(status: number | null = null) {
    super(status === 401 || status === 403 ? '로그인 상태와 급여 조회 권한을 확인해 주세요.' :
      status === 404 ? '아직 조회 가능한 급여 지급 내역이 없어요. 근무 완료 상태를 확인한 뒤 다시 조회해 주세요.' :
      '급여 지급 상태를 확인하지 못했어요. 다시 조회해 주세요.');
    this.name = 'FarmSalaryPaymentError'; this.status = status;
  }
}
const id = (v: unknown) => typeof v === 'number' && Number.isSafeInteger(v) && v > 0;
const time = (v: unknown) => typeof v === 'string' && /(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v));
export async function getFarmSalaryPayment(memberId: number, role: FarmRole, assignmentId: number, signal?: AbortSignal): Promise<FarmSalaryPayment> {
  if (!id(memberId) || !id(assignmentId) || !['WORKER', 'EMPLOYER'].includes(role)) throw new FarmSalaryPaymentError(400);
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener('abort', abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15000);
  try {
    // 소유자 권한은 지급 조회 API에서 검사한다. 성공한 자료를 화면에 노출하기 전에 현재 회원도 확인한다.
    const response = await fetch(`/api/farm/work-assignments/${assignmentId}/salary-payment`, {
      credentials: 'same-origin', cache: 'no-store', redirect: 'error', headers: { Accept: 'application/json' }, signal: controller.signal,
    });
    if (response.status !== 200) throw new FarmSalaryPaymentError(response.status);
    if (!response.headers.get('Content-Type')?.toLowerCase().includes('application/json')) throw new FarmSalaryPaymentError();
    const value: unknown = await response.json();
    if (!value || typeof value !== 'object' || Array.isArray(value)) throw new FarmSalaryPaymentError();
    const v = value as Record<string, unknown>;
    if (!id(v.paymentId) || v.workAssignmentId !== assignmentId || !id(v.amount) || v.currency !== 'KRW' ||
        !['READY', 'CONFIRMING', 'PAID'].includes(String(v.status)) || !time(v.workCompletedAt) ||
        !(v.requestedAt === null || time(v.requestedAt)) || !(v.paidAt === null || time(v.paidAt)) ||
        (v.status === 'PAID' ? v.paidAt === null : v.paidAt !== null)) throw new FarmSalaryPaymentError();
    const member = await getFarmMe(controller.signal);
    if (!member || member.id !== memberId || member.role !== role) throw new FarmSalaryPaymentError(401);
    if (controller.signal.aborted) throw new FarmSalaryPaymentError();
    return { paymentId: v.paymentId as number, workAssignmentId: assignmentId, amount: v.amount as number, currency: 'KRW',
      status: v.status as FarmSalaryPayment['status'], workCompletedAt: v.workCompletedAt as string, requestedAt: v.requestedAt as string | null, paidAt: v.paidAt as string | null };
  } catch (error) {
    if (error instanceof FarmSalaryPaymentError) throw error;
    throw new FarmSalaryPaymentError();
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener('abort', abort); }
}
