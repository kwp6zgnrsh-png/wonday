import { useEffect, useId, useRef, useState } from "react";
import { insuranceGet } from "../../../../../shared/insuranceApi";
import type { InsuranceClaimSummary } from "../../../../../shared/insuranceApi";

type Document = { id: number; name: string; size: number };
export default function ClaimDocuments({ claimId, title = "증빙 자료 업로드" }: { claimId?: number; title?: string }) {
  const inputId = useId();
  const [open, setOpen] = useState(false);
  const [claims, setClaims] = useState<InsuranceClaimSummary[]>([]);
  const [selected, setSelected] = useState("");
  const [files, setFiles] = useState<File[]>([]);
  const [saved, setSaved] = useState<Document[]>([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const requestKeys = useRef(new Map<File, string>());
  const target = claimId ?? Number(selected);
  useEffect(() => {
    if (!open) return;
    const controller = new AbortController();
    if (!claimId) void insuranceGet<InsuranceClaimSummary[]>("/claims", controller.signal)
      .then(setClaims).catch(() => { if (!controller.signal.aborted) setError("보험 로그인과 서버 연결을 확인한 후 다시 열어 주세요."); });
    if (target) void insuranceGet<Document[]>(`/claims/${target}/documents`, controller.signal)
      .then(setSaved).catch(() => { if (!controller.signal.aborted) setError("등록 서류를 조회하지 못했어요. 다시 열어 주세요."); });
    return () => controller.abort();
  }, [open, claimId, target, revision]);
  async function upload() {
    setBusy(true); setError(""); setMessage("");
    try {
      const csrf = await insuranceGet<{ headerName: string; token: string }>("/auth/csrf");
      let completed = 0;
      for (const file of files) {
        let requestKey = requestKeys.current.get(file);
        if (!requestKey) { requestKey = crypto.randomUUID(); requestKeys.current.set(file, requestKey); }
        const body = new FormData(); body.append("file", file);
        const response = await fetch(`/api/insurance/claims/${target}/documents`, {
          method: "POST", credentials: "same-origin", headers: { [csrf.headerName]: csrf.token, "Idempotency-Key": requestKey }, body,
        });
        if (!response.ok) throw new Error(`${completed}개 등록 완료. 나머지 파일을 등록하지 못했어요. 로그인, 파일 형식·크기와 등록 한도(20개)를 확인해 주세요.`);
        completed += 1;
        setFiles(current => current.filter(item => item !== file));
      }
      setMessage(`${completed}개 서류를 등록했어요. 서류 등록으로 심사 결과가 변경되지는 않아요.`);
    } catch (failure) { setError(failure instanceof Error ? failure.message : "서류 등록에 실패했어요."); }
    finally { setBusy(false); setRevision(value => value + 1); }
  }
  return <section className="claim-documents">
    <button type="button" className="secondary claim-documents-toggle" aria-expanded={open} onClick={() => { setOpen(!open); setError(""); }}><span>{title}</span><svg className="claim-documents-chevron" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg></button>
    {open && <div className="claim-documents-body">
      {!claimId && <label>서류를 등록할 청구 건<select value={selected} disabled={busy} onChange={event => { setSelected(event.target.value); setSaved([]); setFiles([]); setMessage(""); setError(""); }}>
        <option value="">청구 건 선택</option>{claims.map(claim => <option key={claim.id} value={claim.id}>#{claim.id} · {claim.productName}</option>)}
      </select></label>}
      {!claimId && claims.length === 0 && <p className="fine">접수된 청구 건이 있어야 증빙 자료를 등록할 수 있어요.</p>}
      <p className="fine">근무 취소 내역, 근무 확인서 등 심사에 필요한 자료를 등록해 주세요. PDF·JPG·PNG, 파일당 1MB 이하, 청구당 최대 20개.</p>
      <label className="claim-file-button" htmlFor={inputId}>＋ 증빙 파일 선택</label>
      <input id={inputId} className="claim-file-input" type="file" multiple accept="application/pdf,image/jpeg,image/png" disabled={busy || !target}
        onChange={event => {
          const next = Array.from(event.target.files ?? []); event.target.value = "";
          if (next.some(file => file.size === 0 || file.size > 1024 * 1024 || !/\.(pdf|jpe?g|png)$/i.test(file.name))) {
            setError("PDF·JPG·PNG 파일을 1MB 이하로 선택해 주세요."); return;
          }
          setFiles(current => [...current, ...next].filter((file, index, all) => all.findIndex(item => item.name === file.name && item.size === file.size && item.lastModified === file.lastModified) === index));
          setError(""); setMessage("");
        }} />
      {files.length > 0 && <ul>{files.map((file, index) => <li key={`${file.name}-${index}`}><span>{file.name} · {Math.ceil(file.size / 1024)}KB</span><button type="button" disabled={busy} onClick={() => setFiles(current => current.filter((_, i) => i !== index))} aria-label={`${file.name} 삭제`}>삭제</button></li>)}</ul>}
      <button type="button" className="primary" disabled={!target || !files.length || busy} onClick={() => void upload()}>{busy ? "서류 등록 중…" : "선택한 서류 등록"}</button>
      {error && <p role="alert">{error}</p>}{message && <p role="status">{message}</p>}
      {target > 0 && <><h4>등록한 서류 {saved.length}개</h4>{saved.map(file => <p className="fine" key={file.id}>{file.name} · {Math.ceil(file.size / 1024)}KB · 등록 완료</p>)}</>}
    </div>}
  </section>;
}
