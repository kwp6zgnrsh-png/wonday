import { useEffect, useState } from "react";
import { adminRequest, AdminApiError } from "../api/adminApi";
type Document = { id: number; name: string; size: number };
export default function ClaimDocumentsPanel({ claimId }: { claimId: number }) {
  const [open, setOpen] = useState(false);
  const [files, setFiles] = useState<Document[] | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    if (!open) return;
    const controller = new AbortController();
    void adminRequest(`admin/claims/${claimId}/documents`, value => {
      if (!Array.isArray(value) || value.some(item => !Number.isSafeInteger(item?.id) || typeof item.name !== "string" || typeof item.size !== "number")) throw new Error("Invalid documents");
      return value as Document[];
    }, controller.signal).then(setFiles).catch(failure => {
      if (!controller.signal.aborted) setError(failure instanceof AdminApiError && failure.status === 403 ? "공개·시연 계정에서는 증빙을 열 수 없어요. 담당자 계정으로 로그인해 주세요." : "증빙을 조회하지 못했어요. 로그인 상태를 확인해 주세요.");
    });
    return () => controller.abort();
  }, [claimId, open]);
  return <section className="panel" aria-label="심사 증빙 자료"><h3>접수 #{claimId} 증빙 자료</h3>
    <button type="button" onClick={() => { setOpen(value => !value); setError(""); }} aria-expanded={open}>등록된 증빙 확인</button>
    {open && <>{error ? <p role="alert">{error}</p> : files === null ? <p role="status">증빙을 불러오고 있어요.</p> : files.length === 0 ? <p>등록된 증빙이 없어요.</p> : <ul>{files.map(file => <li key={file.id}><a href={`/api/insurance/admin/claims/${claimId}/documents/${file.id}`} download>{file.name} · {Math.ceil(file.size / 1024)}KB 다운로드</a></li>)}</ul>}</>}
  </section>;
}
