import { useState } from "react";
import { weatherTermsPages } from "../model/weatherTermsPages";

export default function InsuranceTermsViewer({ terms, onAccepted }: { terms: string; onAccepted?: (accepted: boolean) => void }) {
  const pages = weatherTermsPages(terms);
  const [page, setPage] = useState(0);
  const [checks, setChecks] = useState<Record<number, boolean>>({});
  const [error, setError] = useState("");
  const current = pages[page];
  return <section className="platform-privacy-consent weather-terms-consent" aria-label="상품 약관">
    <div className="privacy-consent-sections">
      <article key={page}><h4>{current.title}</h4>
        {current.html ? <div className="privacy-consent-scroll" tabIndex={0} aria-label={current.title} dangerouslySetInnerHTML={{ __html: current.html }} /> :
          <div className="privacy-consent-scroll insurance-product-terms" tabIndex={0} aria-label={current.title}>{current.text}</div>}
        <label className="check-row weather-terms-item">
          <input type="checkbox" checked={!!checks[page]} onChange={event => {
            const next = { ...checks, [page]: event.target.checked };
            setChecks(next); setError("");
            onAccepted?.(pages.every((_, index) => !!next[index]));
          }} />
          내용을 읽고 동의합니다.
        </label>
      </article>
      <nav className="privacy-consent-pager" aria-label="상품 약관 항목 이동">
        <button type="button" disabled={page === 0} onClick={() => { setError(""); setPage(value => value - 1); }}>← 이전</button>
        <span aria-live="polite">{page + 1} / {pages.length}</span>
        <button type="button" disabled={page === pages.length - 1} onClick={() => {
          if (!checks[page]) { setError("현재 약관에 동의 체크를 해 주세요."); return; }
          setError(""); setPage(value => value + 1);
        }}>다음 →</button>
      </nav>
      {error && <p className="terms-consent-error" role="alert">{error}</p>}
    </div>
  </section>;
}
