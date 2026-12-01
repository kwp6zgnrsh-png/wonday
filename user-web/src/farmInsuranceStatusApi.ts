import { FarmAuthError, getFarmMe } from "./farmAuthApi";

export type FarmInsuranceStatus = "INSURED" | "NOT_INSURED" | "LINK_REQUIRED";
export class FarmInsuranceStatusError extends Error {
  readonly status: number | null;
  constructor(status: number | null = null) {
    super("보험 가입 여부를 확인하지 못했어요.");
    this.name = "FarmInsuranceStatusError";
    this.status = status;
  }
}
async function requireMember(memberId: number, signal: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.role !== "WORKER" || member.id !== memberId) throw new FarmInsuranceStatusError(401);
}
export async function getFarmInsuranceStatus(memberId: number, signal?: AbortSignal): Promise<FarmInsuranceStatus> {
  if (!Number.isSafeInteger(memberId) || memberId <= 0) throw new FarmInsuranceStatusError(401);
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) abort();
  else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 8000);
  try {
    await requireMember(memberId, controller.signal);
    const response = await fetch("/api/farm/me/insurance-status", {
      method: "GET", credentials: "same-origin", cache: "no-store", redirect: "error",
      headers: { Accept: "application/json" }, signal: controller.signal,
    });
    if (!response.ok) throw new FarmInsuranceStatusError(response.status);
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw new FarmInsuranceStatusError();
    const body: unknown = await response.json();
    if (!body || typeof body !== "object" || Array.isArray(body) || !("status" in body) ||
        (typeof body.status !== "string" || !["INSURED", "NOT_INSURED", "LINK_REQUIRED"].includes(body.status))) throw new FarmInsuranceStatusError();
    await requireMember(memberId, controller.signal);
    if (controller.signal.aborted) throw new FarmInsuranceStatusError();
    return body.status as FarmInsuranceStatus;
  } catch (error) {
    if (signal?.aborted || error instanceof FarmInsuranceStatusError) throw error;
    throw new FarmInsuranceStatusError(error instanceof FarmAuthError ? error.status : null);
  } finally {
    globalThis.clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }
}
