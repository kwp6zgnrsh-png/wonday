import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { FormEvent, ReactNode } from "react";
import { getConsultationAvailability, InsuranceConsultationError, sendConsultationMessage } from "../api/insuranceConsultationApi";
import type { ConsultationEvidence, ConsultationResponse, ConsultationTurn } from "../api/insuranceConsultationApi";
import type { InsuranceAuthController } from "../hooks/useInsuranceAuth";
import { InsuranceLogin } from "./InsuranceAuth";
import consultationMascot from "../assets/consultation-mascot.png";
import consultationPhoneMascot from "../assets/consultation-phone-mascot.png";
import "../styles/InsuranceConsultation.css";

function ChatIcon() {
  return <svg className="insurance-icon-line" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M20 11a8 8 0 0 1-8 8H5l-3 3V11a8 8 0 0 1 8-8h2a8 8 0 0 1 8 8ZM7 9h8M7 13h5" /></svg>;
}
type Props = { auth: InsuranceAuthController; onSessionExpired: () => void; onSignup: () => void };

// 홈에만 마운트한다. 기존 홈 DOM·스크롤 위치를 유지하고, 열린 동안 배경을 inert 처리한다.
export default function InsuranceConsultation({ auth, onSessionExpired, onSignup }: Props) {
  const [open, setOpen] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null), panel = useRef<HTMLElement>(null);
  const opened = useRef(false);
  useLayoutEffect(() => {
    const phone = (trigger.current ?? panel.current)?.closest<HTMLElement>(".phone");
    const nav = phone?.querySelector<HTMLElement>(".bottom-nav");
    if (!phone) return;
    const place = () => {
      if (trigger.current && nav) trigger.current.style.bottom = `${nav.offsetHeight + parseFloat(getComputedStyle(nav).marginBottom || "0") + 12}px`;
      if (panel.current) panel.current.style.top = `${phone.querySelector<HTMLElement>(".status-bar")?.offsetHeight ?? 48}px`;
    };
    place();
    if (!open && opened.current) trigger.current?.focus({ preventScroll: true });
    const observer = new ResizeObserver(place);
    if (nav) observer.observe(nav);
    observer.observe(phone);
    return () => observer.disconnect();
  }, [open]);
  useLayoutEffect(() => {
    if (!open || !panel.current) return;
    const current = panel.current, phone = current.closest(".phone");
    const siblings = [...(phone?.children ?? [])].filter(el => !el.contains(current));
    const prior = siblings.map(el => el.hasAttribute("inert"));
    siblings.forEach(el => el.setAttribute("inert", ""));
    current.querySelector<HTMLButtonElement>("button")?.focus({ preventScroll: true });
    return () => {
      siblings.forEach((el, i) => { if (!prior[i]) el.removeAttribute("inert"); });
    };
  }, [open]);
  const refresh = auth.refresh;
  useEffect(() => {
    if (!open) return;
    const check = () => { if (document.visibilityState !== "hidden") void refresh(); };
    window.addEventListener("focus", check); document.addEventListener("visibilitychange", check);
    return () => { window.removeEventListener("focus", check); document.removeEventListener("visibilitychange", check); };
  }, [open, refresh]);
  return <><button type="button" ref={trigger} className="insurance-consultation-fab" aria-label="AI 상담 열기"
    onClick={() => { opened.current = true; setOpen(true); void auth.refresh(); }}><span className="consultation-mascot" aria-hidden="true"><img className="consultation-mascot-body" src={consultationMascot} alt="" /><img className="consultation-mascot-hand" src={consultationMascot} alt="" /></span><ChatIcon /><span>AI 상담</span></button>
    {open && <section ref={panel} className="insurance-consultation" role="dialog" aria-modal="true" aria-labelledby="insurance-consultation-title"
    onKeyDown={event => {
      if (event.key === "Escape") { event.preventDefault(); setOpen(false); }
      if (event.key !== "Tab") return;
      const items = [...(panel.current?.querySelectorAll<HTMLElement>("button:not(:disabled),textarea:not(:disabled),input:not(:disabled),summary,a[href]") ?? [])];
      const first = items[0], last = items.at(-1);
      if (!items.includes(document.activeElement as HTMLElement) && first && last) { event.preventDefault(); (event.shiftKey ? last : first).focus(); }
      else if (event.shiftKey && document.activeElement === first && last) { event.preventDefault(); last.focus(); }
      else if (!event.shiftKey && document.activeElement === last && first) { event.preventDefault(); first.focus(); }
    }}>
    <header className="consultation-header"><button type="button" className="consultation-back" aria-label="상담 닫고 홈으로" onClick={() => setOpen(false)}><svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m14 6-6 6 6 6" /></svg></button>
      <span className="consultation-symbol"><ChatIcon /></span><div><h2 id="insurance-consultation-title">WON데이 AI 상담</h2><p>내 보험금에 대한 궁금증을 해결해요</p></div></header>
    {auth.operation !== null || auth.status === "checking" ? <div className="consultation-notice" role="status">보험 로그인 상태를 확인하고 있어요.</div> :
      auth.status !== "authenticated" || auth.member?.role !== "WORKER" ? <div className="consultation-login">
        <p className="consultation-login-copy">본인 청구 상담을 위해 보험 계정으로 로그인해 주세요.</p>
        <InsuranceLogin auth={auth} onSuccess={() => {}} onSignup={onSignup} />
      </div> : <ConsultationConversation key={auth.member.id} onSessionExpired={onSessionExpired} onCheckSession={() => { void auth.refresh(); }} />}
  </section>}</>;
}

type Completed = { question: string; response: ConsultationResponse };
type Ready = "loading" | "ready" | "disabled" | "error";
const prompts = ["내 보험금 심사는 어디까지 됐어?", "보험금이 아직 입금되지 않은 이유가 뭐야?", "지급 금액은 어떻게 정해졌어?", "이 보험은 어떤 경우에 보상해?"];
function ConsultationConversation({ onSessionExpired, onCheckSession }: { onSessionExpired: () => void; onCheckSession: () => void }) {
  const [availability, setAvailability] = useState<Ready>("loading"), [revision, setRevision] = useState(0);
  const [completed, setCompleted] = useState<Completed[]>([]), [draft, setDraft] = useState("");
  const [pendingQuestion, setPendingQuestion] = useState(""), [error, setError] = useState("");
  const [permissionLost, setPermissionLost] = useState(false);
  const pending = useRef<AbortController | null>(null), sequence = useRef(0), sending = useRef(false);
  const log = useRef<HTMLDivElement>(null), field = useRef<HTMLTextAreaElement>(null);
  const expire = useRef(onSessionExpired); useLayoutEffect(() => { expire.current = onSessionExpired; }, [onSessionExpired]);
  useEffect(() => {
    const controller = new AbortController();
    void getConsultationAvailability(controller.signal).then(value => {
      if (!controller.signal.aborted) setAvailability(value.available ? "ready" : value.enabled ? "error" : "disabled");
    }).catch(failure => {
      if (controller.signal.aborted) return;
      if (status(failure) === 401) { expire.current(); return; }
      if (status(failure) === 403) setPermissionLost(true);
      setAvailability("error");
    });
    return () => controller.abort();
  }, [revision]);
  useEffect(() => () => { ++sequence.current; pending.current?.abort(); sending.current = false; }, []);
  useEffect(() => { log.current?.scrollTo({ top: log.current.scrollHeight, behavior: "instant" }); }, [completed, pendingQuestion, error]);
  useEffect(() => {
    if (!pendingQuestion && document.activeElement === log.current) field.current?.focus({ preventScroll: true });
  }, [pendingQuestion]);
  useLayoutEffect(() => {
    const input = field.current;
    if (!input) return;
    input.style.height = "auto";
    input.style.height = `${Math.min(input.scrollHeight, 112)}px`;
  }, [draft, availability]);
  async function send(question: string) {
    const message = question.trim();
    if (sending.current || availability !== "ready" || permissionLost || !message) return;
    if (message.length > 2000) { setError("질문을 2,000자 이내로 입력해 주세요."); return; }
    const controller = new AbortController(), version = ++sequence.current;
    sending.current = true; pending.current = controller; setPendingQuestion(message); setDraft(""); setError("");
    // 전송 버튼/입력 비활성화로 초점이 body로 빠지지 않게 대화 안에 유지한다.
    log.current?.focus({ preventScroll: true });
    const history: ConsultationTurn[] = completed.slice(-4).flatMap(item => [
      { role: "USER", content: item.question }, { role: "ASSISTANT", content: item.response.answer.slice(0, 2000) },
    ]);
    try {
      const response = await sendConsultationMessage(message, history, controller.signal);
      if (!controller.signal.aborted && sequence.current === version) setCompleted(previous => [...previous, { question: message, response }].slice(-20));
    } catch (failure) {
      if (controller.signal.aborted || sequence.current !== version) return;
      if (status(failure) === 401) { expire.current(); return; }
      if (status(failure) === 403) { setCompleted([]); setDraft(""); setPermissionLost(true); }
      else setDraft(message);
      if (failure instanceof InsuranceConsultationError && failure.code === "CONSULTATION_DISABLED") setAvailability("disabled");
      setError(failure instanceof InsuranceConsultationError ? failure.message : "상담 요청을 확인하지 못했어요. 다시 시도해 주세요.");
    } finally {
      if (sequence.current === version) { sending.current = false; pending.current = null; setPendingQuestion(""); }
    }
  }
  function submit(event: FormEvent) { event.preventDefault(); void send(draft); }
  return <>
    <div className="consultation-log" ref={log} tabIndex={-1} role="log" aria-label="AI 상담 대화" aria-live="polite" aria-relevant="additions">
      <div className="consultation-welcome"><div className="consultation-welcome-copy"><h3>보험금, 무엇이 궁금하세요?</h3><p>심사 진행부터 보험 약관까지<br />내 청구를 바탕으로 알려드릴게요.</p></div><img className="consultation-welcome-mascot" src={consultationPhoneMascot} alt="" aria-hidden="true" /></div>
      {availability === "loading" && <p className="consultation-notice" role="status">AI 상담 연결 상태를 확인하고 있어요.</p>}
      {availability === "disabled" && <p className="consultation-notice" role="status">AI 상담을 준비 중이에요. 잠시 후 다시 이용해 주세요.</p>}
      {availability === "error" && <p className="consultation-notice" role="alert">AI 상담에 연결하지 못했어요.</p>}
      {(availability === "error" || availability === "disabled") && !permissionLost && <button type="button" className="consultation-retry" onClick={() => { setAvailability("loading"); setRevision(v => v + 1); }}>연결 다시 확인</button>}
      {availability === "ready" && !permissionLost && completed.length === 0 && <div className="consultation-prompts">{prompts.map(question =>
        <button type="button" key={question} disabled={!!pendingQuestion} onClick={() => { void send(question); }}><span>{question}</span><span className="consultation-prompt-arrow" aria-hidden="true"><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="m9 6 6 6-6 6" /></svg></span></button>)}</div>}
      {completed.map((turn, index) => <article className="consultation-turn" key={index}>
        <p className="consultation-user">{turn.question}</p><div className="consultation-agent-label"><ChatIcon />WON데이 AI</div>
        <p className="consultation-bubble">{turn.response.answer.split(/(\*\*[^*\n]+\*\*)/g).map((part, i) => part.startsWith("**") && part.endsWith("**") ? <strong key={i}>{part.slice(2, -2)}</strong> : part)}</p>
        {turn.response.evidence.length > 0 && <details className="consultation-evidence"><summary>조회한 근거 {turn.response.evidence.length}건</summary>
          {turn.response.evidence.map((item, i) => <Evidence key={i} item={item} disabled={!!pendingQuestion || permissionLost} onAsk={question => { void send(question); }} />)}
          <p className="consultation-evidence-time">조회 시각 {time(turn.response.answeredAt)} · 이후 상태가 바뀔 수 있어요.</p></details>}
      </article>)}
      {pendingQuestion && <><p className="consultation-user">{pendingQuestion}</p><p className="consultation-notice" role="status">내 청구 내역을 확인하고 있어요…</p></>}
      {error && <p className="consultation-error" role="alert">{error}</p>}
      {permissionLost && <><p className="consultation-error" role="alert">상담 권한을 다시 확인해 주세요. 이전 대화는 지웠어요.</p><button type="button" className="consultation-retry" onClick={onCheckSession}>로그인 상태 다시 확인</button></>}
    </div>
    <form className="consultation-composer" onSubmit={submit} aria-busy={!!pendingQuestion}>
      <label htmlFor="consultation-question">궁금한 내용을 입력하세요</label>
      <div className="consultation-input-row"><textarea id="consultation-question" ref={field} value={draft} maxLength={2000} rows={1}
        placeholder="보험금에 대해 물어보세요" disabled={availability !== "ready" || permissionLost || !!pendingQuestion}
        onChange={event => setDraft(event.target.value)} onKeyDown={event => {
          if (event.key === "Enter" && !event.shiftKey && !event.nativeEvent.isComposing && event.keyCode !== 229) { event.preventDefault(); event.currentTarget.form?.requestSubmit(); }
        }} /><button type="submit" className="consultation-send" aria-label="질문 보내기" disabled={availability !== "ready" || permissionLost || !!pendingQuestion || !draft.trim()}><svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M12 19V5m-6 6 6-6 6 6" /></svg></button></div>
    </form>
  </>;
}
function status(failure: unknown): number | null { return failure !== null && typeof failure === "object" && "status" in failure && typeof failure.status === "number" ? failure.status : null; }
const time = (v: string | null) => v ? new Date(v).toLocaleString("ko-KR", { timeZone: "Asia/Seoul" }) : "기록 없음";
const amount = (v: number | null, currency: string | null = "KRW") => v === null ? "기록 없음" : `${v.toLocaleString("ko-KR")}${currency === "KRW" ? "원" : ` ${currency ?? ""}`}`;
const claimLabels: Record<string, string> = { REVIEWING: "심사 중", ON_HOLD: "심사 보류", APPROVED: "승인", PAID: "지급 완료", REJECTED: "미지급" };
const paymentLabels: Record<string, string> = { READY: "지급 준비", CONFIRMING: "지급 확인 중", PAID: "지급 완료" };
function Rows({ values }: { values: [string, ReactNode][] }) { return <dl>{values.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>; }
function Evidence({ item, onAsk, disabled }: { item: ConsultationEvidence; onAsk: (question: string) => void; disabled: boolean }) {
  if (item.kind === "POLICY_TERMS") return <section className="consultation-facts consultation-policy">
    <h3>{item.facts.productName ?? "보험 상품 선택"}</h3>
    {item.facts.versionNo !== null && <p>{item.facts.scope === "CLAIM" ? `접수 #${item.claimId}의 가입 약관` : "현재 판매 상품 약관"} · 버전 {item.facts.versionNo}</p>}
    {item.facts.products.map(p => <button type="button" key={p.productId} className="consultation-claim-choice" disabled={disabled}
      onClick={() => onAsk(`상품 ${p.productId}번 ${p.productName}의 보장 조건을 약관에서 찾아 설명해줘.`)}>{p.productName}<span>약관 버전 {p.versionNo}</span></button>)}
    {item.facts.scope !== "SELECT_PRODUCT" && item.facts.clauses.length === 0 && <p>질문과 관련된 조항을 찾지 못했어요.</p>}
    {item.facts.clauses.map(c => <details className="consultation-policy-clause" key={c.id}><summary>{c.title} · 원문 보기</summary>
      <blockquote>{c.text}</blockquote><p>출처: {item.facts.productName} 약관 · 버전 {item.facts.versionNo}</p></details>)}
  </section>;
  if (item.kind === "CLAIM_LIST") return <section className="consultation-facts"><h3>조회한 내 청구</h3>
    {item.facts.claims.length === 0 && <p>조회된 청구가 없어요.</p>}
    {item.facts.claims.map(claim => <button type="button" className="consultation-claim-choice" key={claim.id} disabled={disabled}
      onClick={() => onAsk(`${claim.id}번 청구의 심사 상태와 지급 상태를 알려줘.`)}><span>접수 #{claim.id} · {claim.workDate ?? "근무일 미확인"}</span>
      <strong>{claim.productName ?? "보험 청구"}</strong><span>{claimLabels[claim.status] ?? "상태 확인 필요"}</span></button>)}
    {item.facts.hasMore && <button type="button" className="consultation-retry" disabled={disabled}
      onClick={() => onAsk(`${item.facts.nextBeforeClaimId}번 청구보다 이전에 접수된 내 청구를 더 보여줘.`)}>이전 청구 더 보기</button>}</section>;
  const c = item.facts.claim;
  let title: string, values: [string, ReactNode][];
  if (item.kind === "CLAIM_PROGRESS") {
    title = "심사 진행"; values = [["심사 상태", claimLabels[c.status] ?? "상태 확인 필요"], ["접수 시각", time(c.openedAt)], ["최근 변경", time(c.updatedAt)]];
    if (item.facts.holdReason) values.push(["보류 사유", item.facts.holdReason]);
  } else if (item.kind === "CLAIM_DECISION") {
    title = "지급 판정"; const a = item.facts.approval;
    values = [["심사 상태", claimLabels[c.status] ?? "상태 확인 필요"]];
    if (item.facts.rejectionReason) values.push(["거절 사유", item.facts.rejectionReason]);
    if (a) values.push(["승인 금액", amount(a.amount, a.currency)], ["위험지수", a.targetIndex ?? "기록 없음"], ["점수", a.score ?? "기록 없음"],
      ["적용 규칙", a.ruleVersion ?? "기록 없음"], ["기준 금액", amount(a.scheduledAmount, a.currency)], ["연간 한도", amount(a.annualLimit, a.currency)], ["심사 당시 잔여 한도", amount(a.annualRemaining, a.currency)]);
    else values.push(["승인 금액 근거", "저장된 승인 기록 없음"]);
  } else {
    title = "실제 지급 상태"; const f = item.facts;
    values = [["지급 기록", f.paymentRecordExists ? "있음" : "없음"], ["지급 상태", f.paymentStatus ? paymentLabels[f.paymentStatus] ?? "상태 확인 필요" : "기록 없음"],
      ["지급 금액", amount(f.amount, f.currency)], ["지급 요청 시각", time(f.requestedAt)], ["지급 완료 시각", time(f.paidAt)]];
  }
  return <section className="consultation-facts"><h3>{title} · 접수 #{c.id}</h3><p>{c.productName ?? "보험 청구"}{c.workDate ? ` · 근무일 ${c.workDate}` : ""}</p><Rows values={values} /></section>;
}
