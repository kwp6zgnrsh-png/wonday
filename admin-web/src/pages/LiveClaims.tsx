import "../adminLogin.css";
import wooriSymbol from "../assets/woori-financial-symbol.ico";
import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { insuranceClaimStatus, insuranceGet, insurancePost, insuranceStatus } from "../../../shared/insuranceApi";
import type { InsuranceClaimEvidence, InsuranceClaimSummary, InsuranceMember } from "../../../shared/insuranceApi";
import { Badge, DetailHeader, Empty, SectionHead } from "../components/ui";
import { OperationsWorkspace, OperationsSummary, OperationsPlaceholder } from "../components/OperationsPresentation";
import Icon from "../components/Icon";
import { dateTime } from "../lib/presentation";

type Summary = InsuranceClaimSummary & { memberName: string };
type Detail = InsuranceClaimEvidence & { claim: Summary };
type Page<T> = { items: T[]; nextBeforeId: number | null };
type History = { action: string; reason: string | null; createdAt: string };

export default function LiveClaims({ selected, select }: { selected: number | null; select: (id?: number) => void }) {
  const [member, setMember] = useState<InsuranceMember | null>();
  const [cursor, setCursor] = useState<number | null>(null);
  const [page, setPage] = useState<Page<Summary>>();
  const [detail, setDetail] = useState<{ detail: Detail; rejection?: History }>();
  const [revision, setRevision] = useState(0);
  const [error, setError] = useState("");
  const invalidCredentials = error === "아이디와 비밀번호를 확인해 주세요.";
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [signup,setSignup] = useState(false);
  const [signupMessage,setSignupMessage] = useState("");
  const [verificationNotice,setVerificationNotice] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    async function load() {
      setError("");
      try {
        const session = await insuranceGet<InsuranceMember>("/auth/me", signal);
        if (signal.aborted) return;
        setMember(session);
        if (session.role !== "ADMIN") return;
        if (selected === null) {
          const result = await insuranceGet<Page<Summary>>(`/admin/claims${cursor ? `?beforeId=${cursor}` : ""}`, signal);
          if (!signal.aborted) setPage(result);
        } else {
          const result = await insuranceGet<Detail>(`/admin/claims/${selected}`, signal);
          const rejection = result.claim.status === "REJECTED"
            ? (await insuranceGet<Page<History>>(`/admin/claims/${selected}/history`, signal)).items.find((entry) => entry.action === "REJECT")
            : undefined;
          if (!signal.aborted) setDetail({ detail: result, rejection });
        }
      } catch (failure) {
        if (signal.aborted) return;
        if ([401, 403].includes(insuranceStatus(failure) ?? 0)) {
          setMember(null);
          setPage(undefined);
          setDetail(undefined);
          setNotice("");
        }
        else setError(insuranceStatus(failure) === 404 ? "접수 내역을 찾을 수 없어요." : "접수 내역을 불러오지 못했어요.");
      }
    }
    void load();
    return () => controller.abort();
  }, [selected, cursor, revision]);

  async function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError("");
    try {
      await insurancePost("/auth/login", new URLSearchParams({ loginId: String(form.get("loginId")).trim(), password: String(form.get("password")) }));
      setRevision((value) => value + 1);
    } catch (failure) {
      setError(insuranceStatus(failure) === 401 ? "아이디와 비밀번호를 확인해 주세요." : "로그인할 수 없어요. 잠시 후 다시 시도해 주세요.");
    } finally {
      setBusy(false);
    }
  }

  async function logout() {
    setBusy(true);
    setError("");
    try {
      await insurancePost("/auth/logout");
      setMember(null);
      setDetail(undefined);
      setPage(undefined);
      setNotice("");
    } catch {
      setError("로그아웃하지 못했어요. 다시 시도해 주세요.");
    } finally {
      setBusy(false);
    }
  }

  async function reject(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const reason = String(new FormData(event.currentTarget).get("reason")).trim();
    if (!reason || busy) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await insurancePost(`/admin/claims/${selected}/reject`, { reason });
      setDetail(undefined);
      setPage(undefined);
      setNotice("반려를 저장했습니다. 고객의 청구현황에 표시됩니다.");
      setRevision((value) => value + 1);
    } catch (failure) {
      const status = insuranceStatus(failure);
      if (status === 401 || status === 403) {
        setMember(null);
        setDetail(undefined);
        setPage(undefined);
      }
      setError(status === 409 ? "이미 처리된 접수입니다. 다시 조회해 주세요." : "반려 처리 결과를 확인하지 못했어요. 다시 조회해 주세요.");
    } finally {
      setBusy(false);
    }
  }

  function refresh() {
    setPage(undefined);
    setDetail(undefined);
    setRevision((value) => value + 1);
  }

  if (member?.role !== "ADMIN") return (
    <section className="admin-login-layout">
      <div className="admin-login-welcome"><div className="admin-login-brand"><img src={wooriSymbol} alt=""/><span>WONDAY</span></div><span className="admin-login-eyebrow">INSURANCE OPERATIONS</span><h2>안녕하세요,<br/>WON데이 보험입니다.</h2><p>고객의 오늘을 지키는 보험 운영,<br/>WON데이에서 함께 시작하세요.</p></div>
      <div className="admin-login-card"><h2>{signup ? "회원가입" : "다시 만나 반가워요"}</h2><p className="admin-login-description">{signup ? "계정 정보를 입력해 주세요." : "관리자 계정으로 로그인해 주세요."}</p>
      {error && <p className="admin-login-error" role="alert">{error}</p>}{signupMessage && <p role="status">{signupMessage}</p>}
      {member === undefined && !error ? <p role="status">로그인 상태 확인 중…</p> : signup ? <form className="admin-login-form" onSubmit={event=>{event.preventDefault();setVerificationNotice("회사 이메일과 전화번호 인증을 완료해야 가입할 수 있습니다. 인증 서비스 설정을 준비 중입니다.");}}>
      <label><span>이름</span><input name="name" placeholder="이름" required maxLength={100} disabled={busy}/></label>
      <label><span>사원번호</span><input name="employeeNumber" placeholder="사원번호" required maxLength={40} disabled={busy}/></label>
      <label><span>회사 이메일</span><div className="admin-verification-field"><input name="companyEmail" type="email" placeholder="회사 이메일 주소" autoComplete="email" required maxLength={254} disabled={busy}/><button type="button" onClick={()=>setVerificationNotice("허용할 회사 이메일 도메인과 이메일 발송 서비스 설정이 필요합니다.")}>인증 요청</button></div></label>
      <label><span>이메일 인증번호</span><div className="admin-verification-field"><input name="emailCode" placeholder="이메일 인증번호 6자리" inputMode="numeric" maxLength={6} disabled={busy}/><button type="button" onClick={()=>setVerificationNotice("회사 이메일로 받은 인증번호를 서버에서 확인한 뒤 인증이 완료됩니다. 현재 발송 서비스 설정을 준비 중입니다.")}>확인</button></div></label>
      <label><span>전화번호</span><div className="admin-verification-field"><input name="phone" type="tel" placeholder="휴대전화 번호" autoComplete="tel" required maxLength={20} disabled={busy}/><button type="button" onClick={()=>setVerificationNotice("문자 발송 서비스 연결 후 인증번호를 요청할 수 있습니다.")}>인증 요청</button></div></label>
      <label><span>문자 인증번호</span><div className="admin-verification-field"><input name="phoneCode" placeholder="문자 인증번호 6자리" inputMode="numeric" maxLength={6} disabled={busy}/><button type="button" onClick={()=>setVerificationNotice("휴대전화로 받은 인증번호를 서버에서 확인한 뒤 인증이 완료됩니다. 현재 문자 발송 서비스 설정을 준비 중입니다.")}>확인</button></div></label>
      {verificationNotice && <p className="admin-signup-note" role="status">{verificationNotice}</p>}
      <label><span>아이디</span><input name="loginId" placeholder="아이디" autoComplete="username" required maxLength={100} disabled={busy}/></label>
      <label><span>비밀번호</span><input name="password" placeholder="비밀번호 (8자 이상)" type="password" minLength={8} maxLength={72} autoComplete="new-password" required disabled={busy}/></label>
      <p className="admin-signup-note">회원가입 후 관리자 권한 승인이 필요합니다.</p><button className="primary" disabled={busy}>{busy?"가입 중…":"회원가입"}</button></form> : <form className="admin-login-form" onSubmit={login}>
          <label><span>아이디</span><input name="loginId" placeholder="아이디" autoComplete="username" required maxLength={100} disabled={busy} aria-invalid={invalidCredentials} aria-describedby={invalidCredentials ? "admin-login-id-error" : undefined} onChange={()=>setError("")}/>{invalidCredentials && <small id="admin-login-id-error" className="admin-field-error">아이디 또는 비밀번호가 올바르지 않습니다.</small>}</label>
          <label><span>비밀번호</span><input name="password" placeholder="비밀번호" type="password" autoComplete="current-password" required disabled={busy} aria-invalid={invalidCredentials} aria-describedby={invalidCredentials ? "admin-login-password-error" : undefined} onChange={()=>setError("")}/>{invalidCredentials && <small id="admin-login-password-error" className="admin-field-error">아이디 또는 비밀번호가 올바르지 않습니다.</small>}</label>
          <button className="primary" disabled={busy}>{busy?"로그인 중…":"로그인"}</button>
        </form>}
        <div className="admin-login-bottom"><span>{signup ? "이미 계정이 있으신가요?" : "아직 계정이 없으신가요?"}</span><button type="button" disabled={busy} onClick={()=>{setSignup(!signup);setError("");setSignupMessage("");}}>{signup?"로그인":"회원가입"}</button></div>
      </div>
    </section>
  );

  const active = detail?.detail.claim.id === selected ? detail : undefined;
  const visibleClaims = page?.items ?? (active ? [active.detail.claim] : []);
  return <div className="live-claims live-claims-workspace">
    <OperationsWorkspace left={<>
      <OperationsSummary title="보상 접수" count={visibleClaims.length}>
        <p className="live-loaded-scope">현재 불러온 접수 기준</p>
        <div className="operations-job-counts">{["REVIEWING", "APPROVED", "REJECTED"].map(status => <span key={status}>{insuranceClaimStatus(status)} <strong>{visibleClaims.filter(claim => claim.status === status).length}</strong></span>)}</div>
        <button className="text-button" onClick={logout} disabled={busy}><Icon name="exit" size={16} /> 로그아웃</button>
      </OperationsSummary>
      <section className="panel review-selection-list-panel live-claim-list">
        <SectionHead title="보험 접수 내역" description={member.name} />
        {visibleClaims.length ? <div className="table-scroll"><table className="live-selectable-table">
          <thead><tr><th scope="col">접수 번호</th><th scope="col">고객</th><th scope="col">상품</th><th scope="col">접수 시각</th><th scope="col">상태</th></tr></thead>
          <tbody>{visibleClaims.map(claim => <tr key={claim.id} className={selected === claim.id ? "selected-row" : ""}>
            <td><button className="text-button" aria-pressed={selected === claim.id} onClick={() => { if (!busy) { setDetail(undefined); setNotice(""); select(claim.id); } }}>#{claim.id}</button></td>
            <td><strong>{claim.memberName}</strong></td><td>{claim.productName}</td><td>{dateTime(claim.openedAt)}</td><td><span data-stage={claim.status}><Badge>{insuranceClaimStatus(claim.status)}</Badge></span></td>
          </tr>)}</tbody>
        </table></div> : selected === null && page ? <Empty title="보험 접수 내역이 없어요" description="자동 접수된 건이 여기에 표시됩니다." /> : <p role="status">접수 내역을 불러오는 중…</p>}
        {selected === null && page && <div className="live-page-controls">
          {cursor !== null && <button className="secondary" onClick={() => { setPage(undefined); setCursor(null); }}>첫 페이지</button>}
          {page.nextBeforeId !== null && <button className="secondary" onClick={() => { setPage(undefined); setCursor(page.nextBeforeId); }}>다음 페이지</button>}
        </div>}
      </section>
    </>}>
      <div className="live-workspace-toolbar"><span>보상 심사</span><span>{member.name}</span></div>
      {error && <div className="panel" role="alert">{error} <button className="text-button" onClick={refresh} disabled={busy}>다시 조회</button></div>}
      {notice && <div className="notice notice-green" role="status">{notice}</div>}
      {selected === null ? <OperationsPlaceholder title="좌측 리스트에서 접수를 선택하세요" description="고객의 근무 약정과 취소 근거를 확인하고 보상 접수를 심사할 수 있습니다." /> : active ? <section className="panel detail-panel review-selected-content live-review-detail">
        <DetailHeader eyebrow="보상 접수" title={`#${selected}`} onClose={() => { if (!busy) select(); }} />
        <div className="detail-content review-detail-columns">
          <section className="live-evidence-column"><h3>접수 근거</h3><dl className="live-claim-facts">
            <dt>상태</dt><dd><span data-stage={active.detail.claim.status}><Badge>{insuranceClaimStatus(active.detail.claim.status)}</Badge></span></dd>
            <dt>고객</dt><dd>{active.detail.claim.memberName}</dd>
            <dt>상품 · 계약</dt><dd>{active.detail.claim.productName} · #{active.detail.claim.contractId}</dd>
            <dt>근무</dt><dd>{active.detail.work.agreedWorkDate} · {active.detail.work.agreedWorkLocation}</dd>
            <dt>취소 시각</dt><dd>{dateTime(active.detail.intakeSource.occurredAt)}</dd>
            <dt>근무 취소 사유</dt><dd>{active.detail.intakeSource.reasonDetail || "기록 없음"}</dd>
            {active.detail.claim.status === "REJECTED" && <><dt>반려 사유</dt><dd>{active.rejection?.reason || "기록 없음"}</dd><dt>반려 시각</dt><dd>{dateTime(active.rejection?.createdAt ?? active.detail.claim.updatedAt)}</dd></>}
          </dl></section>
          <section className="live-decision-column"><h3>심사 결정</h3>
            <div className="live-status-surface"><span>현재 접수 상태</span><strong>{insuranceClaimStatus(active.detail.claim.status)}</strong></div>
            {active.detail.claim.status === "REVIEWING" ? <form className="live-claim-form" onSubmit={reject}>
              <label>반려 사유<textarea name="reason" required maxLength={1000} rows={4} /></label>
              <small>입력한 사유가 고객의 청구 상세에 표시됩니다.</small>
              <button className="primary full-width" disabled={busy}>반려 처리</button>
            </form> : <p className="supporting-copy">처리된 접수의 상태와 사유를 확인하세요.</p>}
          </section>
        </div>
      </section> : <section className="panel"><button className="secondary" onClick={() => select()} disabled={busy}>목록으로</button>{!error && <p role="status">접수 상세를 불러오는 중…</p>}</section>}
    </OperationsWorkspace>
  </div>;
}
