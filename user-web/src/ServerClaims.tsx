import { useEffect, useState } from "react";
import { insuranceGet, insurancePost, insuranceClaimStatus } from "../../shared/insuranceApi";
import type { InsuranceClaimSummary } from "../../shared/insuranceApi";

export default function ServerClaims({ notifications = false, selectedId, onOpen }: { notifications?: boolean; selectedId?: number; onOpen?: (id: number) => void }) {
  const [claims, setClaims] = useState<InsuranceClaimSummary[]>();
  const [reasons, setReasons] = useState<Record<number, string>>({});
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const [review, setReview] = useState<number | null>(null);
  const [documents, setDocuments] = useState(false);
  const [message, setMessage] = useState("");
  const [files, setFiles] = useState<File[]>([]);
  useEffect(() => {
    const controller = new AbortController();
    async function load() {
      try {
        const rows = await insuranceGet<InsuranceClaimSummary[]>("/claims", controller.signal);
        const details = await Promise.all(rows.filter(row => row.status === "REJECTED").map(async row => {
          const detail = await insuranceGet<{ rejectionReason: string | null }>(`/claims/${row.id}`, controller.signal);
          return [row.id, detail.rejectionReason || "등록된 사유 없음"] as const;
        }));
        if (!controller.signal.aborted) { setClaims(rows); setReasons(Object.fromEntries(details)); setError(""); }
      } catch {
        if (!controller.signal.aborted) setError("보험 계정으로 로그인한 뒤 청구 내역을 조회해 주세요.");
      }
    }
    void load();
    const refresh = () => setRevision(value => value + 1);
    window.addEventListener("focus", refresh);
    return () => { controller.abort(); window.removeEventListener("focus", refresh); };
  }, [revision]);
  return <section className="card">
    <h3>{notifications ? "청구 알림" : "청구 현황"}</h3>
    {error && <><p role="alert">{error}</p><form onSubmit={async event => {
      event.preventDefault();
      const data = new FormData(event.currentTarget);
      try {
        await insurancePost("/auth/login", new URLSearchParams({ loginId: String(data.get("loginId")).trim(), password: String(data.get("password")) }));
        setRevision(value => value + 1);
      } catch { setError("아이디와 비밀번호 및 서버 연결을 확인해 주세요."); }
    }}>
      <label>보험 아이디<input name="loginId" required autoComplete="username" /></label>
      <label>비밀번호<input name="password" required type="password" autoComplete="current-password" /></label>
      <button className="primary">로그인하고 조회</button>
    </form></>}
    <button className="secondary" onClick={() => setRevision(value => value + 1)}>새로고침</button>
    {!error && !claims && <p role="status">조회 중…</p>}
    {!error && claims?.length === 0 && <p>접수된 청구가 없어요.</p>}
    {!error && notifications && claims?.filter(claim => claim.status === "REJECTED").length === 0 && <p>새 청구 알림이 없어요.</p>}
    {!error && claims?.filter(claim => !notifications || claim.status === "REJECTED").map(claim => notifications ? <article key={claim.id}>
      <h4>{claim.productName} 청구가 반려되었어요</h4>
      <p>접수 #{claim.id} · {reasons[claim.id]}</p>
      <button className="primary" onClick={() => onOpen?.(claim.id)}>청구 현황 확인</button>
    </article> : <details key={claim.id} open={selectedId === claim.id || undefined}>
      <summary>#{claim.id} · {claim.productName} · {insuranceClaimStatus(claim.status)}</summary>
      <p>처리 시각 {new Date(claim.updatedAt).toLocaleString("ko-KR", { timeZone: "Asia/Seoul" })}</p>
      {claim.status === "REJECTED" && <p>반려 사유 {reasons[claim.id]}</p>}
      {claim.status === "REJECTED" && <button className="secondary" onClick={() => { setReview(claim.id); setDocuments(false); setMessage(""); setFiles([]); }}>재검토 요청</button>}
    </details>)}
    {review !== null && <section aria-label="재검토 요청" className="card">
      <h3>접수 #{review} 재검토 요청</h3>
      <p>반려 사유 {reasons[review]}</p>
      <label>재검토 사유<textarea value={message} onChange={event => setMessage(event.target.value)} placeholder="다시 확인이 필요한 내용을 입력해 주세요." /></label>
      <button className="secondary" onClick={() => setDocuments(true)}>필요 서류 등록</button>
      {documents && <section aria-label="필요 서류 등록">
        <h4>필요 서류 등록</h4>
        <p>취소 사유와 근무 내용을 확인할 수 있는 자료를 선택해 주세요. 추가 서류는 담당자 안내에 따라 준비해 주세요.</p>
        <label>증빙 서류<input type="file" multiple accept="image/*,.pdf" onChange={event => setFiles(Array.from(event.target.files ?? []))} /></label>
        {files.map((file, index) => <p key={`${file.name}-${index}`}>{file.name} <button type="button" onClick={() => setFiles(current => current.filter((_, position) => position !== index))}>삭제</button></p>)}
      </section>}
      <p className="fine">재검토 접수와 서류 전송은 준비 중입니다. 입력 내용과 선택한 파일은 이 화면에서 확인할 수 있습니다.</p>
      <button className="primary" disabled>재검토 접수 준비 중</button>
      <button className="secondary" onClick={() => setReview(null)}>닫기</button>
    </section>}
  </section>;
}
