import { useState } from "react";
import { weatherTermsPages } from "../model/weatherTermsPages";

export default function WeatherTermsConsent({ serverTerms, onAccepted }: {
  serverTerms: string; onAccepted: (accepted: boolean) => void;
}) {
  const [open, setOpen] = useState(true);
  const [page, setPage] = useState(0);
  const [checks, setChecks] = useState<Record<number, boolean>>({});
  const [guide, setGuide] = useState(false);
  const [pageError, setPageError] = useState("");
  const pages = weatherTermsPages(serverTerms);
  const count = pages.length;
  const accepted = Array.from({ length: count }, (_, index) => !!checks[index]).every(Boolean);
  const current = pages[page];
  const title = current.title;
  function check(value: boolean) {
    const next = { ...checks, [page]: value };
    setChecks(next);
    setPageError("");
    onAccepted(Array.from({ length: count }, (_, index) => !!next[index]).every(Boolean));
  }
  return <section className="platform-privacy-consent weather-terms-consent" aria-label="보험 가입 약관 동의">
    <label className="check-row weather-terms-summary">
      <input name="termsAccepted" type="checkbox" required checked={accepted} onChange={() => { setOpen(true); setGuide(true); }} />
      보험 가입 약관 확인 및 동의
    </label>
    {guide && <p className="privacy-consent-guide" role="status">아래 약관을 읽고, 이전·다음 버튼으로 페이지를 넘겨 각 항목에 동의해 주세요. 모두 동의하면 위 체크가 표시돼요.</p>}
    <button type="button" className="text-button" aria-expanded={open} onClick={() => setOpen(value => !value)}>보험 약관 자세히 보기 {open ? "⌃" : "⌄"}</button>
    {open && <div className="privacy-consent-sections">
      <article key={page}>
        <h4>{title}</h4>
        {current.html ? <div className="privacy-consent-scroll" tabIndex={0} aria-label={title} dangerouslySetInnerHTML={{ __html: current.html }} /> :
          <div className="privacy-consent-scroll insurance-product-terms" tabIndex={0} aria-label={title}>{current.text}</div>}
        <label className="check-row weather-terms-item"><input type="checkbox" checked={!!checks[page]} onChange={event => check(event.target.checked)} />
          내용을 읽고 동의합니다.
        </label>
      </article>
      <nav className="privacy-consent-pager" aria-label="보험 약관 항목 이동">
        <button type="button" disabled={page === 0} onClick={() => { setPageError(""); setPage(value => value - 1); }}>← 이전</button>
        <span aria-live="polite">{page + 1} / {count}</span>
        <button type="button" disabled={page === count - 1} onClick={() => {
          if (!checks[page]) { setPageError("현재 약관에 동의 체크를 해 주세요."); return; }
          setPageError(""); setPage(value => value + 1);
        }}>다음 →</button>
      </nav>
      {pageError && <p className="terms-consent-error" role="alert">{pageError}</p>}
    </div>}
    <p className="fine" aria-live="polite">확인 완료 {Object.values(checks).filter(Boolean).length} / {count}</p>
  </section>;
}
