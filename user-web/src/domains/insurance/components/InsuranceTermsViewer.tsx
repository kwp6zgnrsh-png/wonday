import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { weatherTermsPages } from "../model/weatherTermsPages";

function PlainTerms({ text, title }: { text: string; title: string }) {
  const lines = text.split(/\r?\n/).map(line => line.trim());
  const first = lines.findIndex(line => !!line);
  return <div className="insurance-product-terms terms-plain-content">{lines.map((line, index) => {
    if (!line || (index === first && line === title)) return null;
    const definition = line.match(/^(보험계약자|피보험자|보험금 수령권자|확정 작업|등록 작업일|적격 기상취소|보장기준일급|기준 관측소)\s{2,}(.+)$/);
    if (definition) return <p className="terms-definition" key={index}>
      <strong>{definition[1]}</strong><span>{definition[2].trim()}</span>
    </p>;
    return /^(?:제\s*\d+\s*조|별표\s*\d|\[[^\]]+\])/.test(line)
      ? <h3 key={index}>{line}</h3> : <p key={index}>{line}</p>;
  })}</div>;
}function TermsDocument({ terms, host, onClose, onAgree }: {
  terms: string; host: HTMLElement; onClose: () => void; onAgree: () => void;
}) {
  const pages = weatherTermsPages(terms);
  const [zoom, setZoom] = useState(100);
  const dialog = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    const siblings = Array.from(host.children).filter((node): node is HTMLElement => node instanceof HTMLElement && node !== dialog.current);
    const states = siblings.map(node => node.inert);
    siblings.forEach(node => { node.inert = true; });
    dialog.current?.focus();
    return () => {
      siblings.forEach((node, index) => { node.inert = states[index]; });
      previous?.focus();
    };
  }, [host]);
  return createPortal(<div ref={dialog} className="consent-document-viewer weather-terms-document weather-terms-consent"
    role="dialog" aria-modal="true" aria-label="보험 상품 약관 전체보기" tabIndex={-1} onKeyDown={event => {
      if (event.key === "Escape") { event.stopPropagation(); onClose(); }
      if (event.key === "Tab") {
        const nodes = dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled), [tabindex="0"]');
        if (!nodes?.length) return;
        if (event.shiftKey && (document.activeElement === nodes[0] || document.activeElement === dialog.current)) {
          event.preventDefault(); nodes[nodes.length - 1].focus();
        } else if (!event.shiftKey && document.activeElement === nodes[nodes.length - 1]) {
          event.preventDefault(); nodes[0].focus();
        }
      }
    }}>
    <header><div><small>상품 약관</small><h2>보험 약관 전체보기</h2></div>
      <button type="button" aria-label="보험 약관 닫기" onClick={onClose}>×</button></header>
    <div className="consent-document-toolbar"><span>전체 문서</span><div>
      <button type="button" aria-label="약관 축소" disabled={zoom === 100} onClick={() => setZoom(value => value - 10)}>−</button>
      <output aria-live="polite">{zoom}%</output>
      <button type="button" aria-label="약관 확대" disabled={zoom === 150} onClick={() => setZoom(value => value + 10)}>＋</button>
    </div></div>
    <div className="consent-document-scroll weather-terms-full-scroll" role="region" tabIndex={0} aria-label="상품 약관 전체 내용, 스크롤하여 읽기">
      <details className="weather-terms-contents"><summary>약관 목차 <span>{pages.length}개 항목</span></summary><nav aria-label="약관 목차">{pages.map((page, index) => <button type="button" key={index} onClick={() => dialog.current?.querySelector<HTMLElement>(`[data-terms-section="${index}"]`)?.scrollIntoView({ block: "start", behavior: "smooth" })}>{page.title}</button>)}</nav></details>
      <div className="consent-document-paper" style={{ fontSize: 14 * zoom / 100 }}>
        {pages.map((page, index) => <article className="consent-document-section" data-terms-section={index} key={index}>
          <div className="weather-terms-chapter-label">{String(index + 1).padStart(2, "0")} / {String(pages.length).padStart(2, "0")}</div>
          <h2 className="weather-terms-chapter-title">{page.title}</h2>
          {page.html ? <div dangerouslySetInnerHTML={{ __html: page.html }} /> : <PlainTerms text={page.text ?? ""} title={page.title} />}
        </article>)}
      </div>
    </div>
    <footer><button type="button" className="primary weather-terms-confirm" disabled={!terms.trim()} onClick={onAgree}>동의하고 닫기</button></footer>
  </div>, host);
}

export default function InsuranceTermsViewer({ terms, onAccepted, name, label = "[필수] 상품 약관 동의", required = false }: {
  terms: string; onAccepted?: (accepted: boolean) => void; name?: string; label?: string; required?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const [accepted, setAccepted] = useState(false);
  const [host, setHost] = useState<HTMLElement | null>(null);
  const anchor = useRef<HTMLElement>(null);
  function openTerms() {
    setHost(anchor.current?.closest<HTMLElement>(".phone") ?? document.body);
    setOpen(true);
  }
  return <section ref={anchor} className="platform-privacy-consent weather-terms-consent" aria-label="상품 약관">
    <div className="weather-terms-summary">
      <label className="check-row weather-terms-item">
        <input type="checkbox" name={name} required={required} checked={accepted} disabled={!terms.trim()}
          aria-haspopup="dialog" aria-expanded={open} onChange={() => {
            if (accepted) { setAccepted(false); onAccepted?.(false); }
            else openTerms();
          }} />
        <span>{label}</span>
      </label>
      <button type="button" className="weather-terms-open" aria-expanded={open} aria-haspopup="dialog"
        onClick={openTerms}>전체보기</button>
    </div>
    {open && host && <TermsDocument terms={terms} host={host} onClose={() => setOpen(false)}
      onAgree={() => { setAccepted(true); onAccepted?.(true); setOpen(false); }} />}
  </section>;
}