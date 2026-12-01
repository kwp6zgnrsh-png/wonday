const base = "/api/insurance";

export class InsuranceApiError extends Error {
  readonly status: number;
  constructor(status: number) {
    super(`Insurance API returned ${status}`);
    this.status = status;
  }
}

async function request(path: string, init?: RequestInit) {
  const response = await fetch(base + path, { credentials: "same-origin", cache: "no-store", ...init });
  if (!response.ok) throw new InsuranceApiError(response.status);
  return response;
}

export async function insuranceGet<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await request(path, { signal });
  return response.json();
}

export async function insurancePost(path: string, body?: URLSearchParams | Record<string, string>, signal?: AbortSignal) {
  const csrf = await insuranceGet<{ headerName: string; token: string }>("/auth/csrf", signal);
  const headers = new Headers({ [csrf.headerName]: csrf.token });
  if (body && !(body instanceof URLSearchParams)) headers.set("Content-Type", "application/json");
  await request(path, { method: "POST", headers, body: body instanceof URLSearchParams ? body : JSON.stringify(body), signal });
}

export type InsuranceMember = { id: number; name: string; role: "ADMIN" | "WORKER" };

export function insuranceStatus(error: unknown) {
  return error instanceof InsuranceApiError ? error.status : undefined;
}

export function insuranceClaimStatus(status: string) {
  switch (status) {
    case "REVIEWING": return "심사 중";
    case "REJECTED": return "반려";
    case "APPROVED": return "승인";
    case "PAID": return "지급 완료";
    default: return status;
  }
}

export interface InsuranceClaimSummary {
  id: number;
  productName: string;
  contractId: number;
  assignmentId: number;
  status: string;
  openedAt: string;
  updatedAt: string;
}

export interface InsuranceClaimEvidence {
  intakeSource: { reasonDetail: string | null; occurredAt: string };
  work: { agreedWorkDate: string; agreedWorkLocation: string };
}
