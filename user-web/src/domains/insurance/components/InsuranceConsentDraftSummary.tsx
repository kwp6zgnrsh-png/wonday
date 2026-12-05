import { useEffect, useState } from "react";
import { insuranceGet } from "../../../../../shared/insuranceApi";
import type { PlatformConsentDraft } from "../model/platformConsentDraft";
const labels: Record<string,string> = { "1-0":"A. 수집·이용", "2-0":"B. 회사 → 플랫폼 제공", "3-0":"C. 플랫폼 → 회사 제공", "4-0":"D-1. 외국인등록번호 수집·이용", "4-1":"D-2. 외국인등록번호 제공", "5-0":"E-1. 급여계좌 혜택 확인 (선택)", "5-1":"E-2. 급여계좌 정보 제공 (선택)" };
export default function InsuranceConsentDraftSummary() {
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState<PlatformConsentDraft | null>();
  const [error, setError] = useState("");
  useEffect(() => {
    if (!open) return;
    const controller = new AbortController();
    void insuranceGet<PlatformConsentDraft | null>("/member/consent-draft", controller.signal).then(setDraft).catch(() => { if (!controller.signal.aborted) setError("초안 선택을 조회하지 못했어요."); });
    return () => controller.abort();
  }, [open]);
  return <section className="insurance-consent-summary"><button className="insurance-consent-summary-toggle" type="button" aria-expanded={open} onClick={() => setOpen(value => !value)}><span>가입 때 확인한 동의서 초안 선택</span><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg></button>
    {open && <div className="insurance-consent-summary-body">{error ? <p role="alert">{error}</p> : draft === undefined ? <p role="status">불러오는 중이에요.</p> : !draft ? <p>보관된 초안 선택이 없어요.</p> : <><p>{draft.version} · 실제 연동 동의와 별도로 보관한 초안입니다.</p><ul>{Object.entries(labels).map(([key,label]) => <li key={key}>{label}: {draft.items[key] ? "체크함" : "체크하지 않음"}</li>)}</ul></>}</div>}
  </section>;
}
