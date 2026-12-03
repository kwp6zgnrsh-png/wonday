import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import type { InsuranceSessionMember } from "../api/insuranceAuthApi";
import type { PlatformLinkStatus } from "../api/insurancePlatformLinkApi";
import { useInsurancePlatformLink } from "../hooks/useInsurancePlatformLink";
import { agriworkName } from "../../farm/model/agriworkBrand";
import consentSections from "../model/platformConsentSections.json";

const consentTime = new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short" });
export default function InsurancePlatformLink({ member, onStatus, onComplete, onSessionCheck, onSessionExpired }: {
  member: InsuranceSessionMember; onStatus: (status: PlatformLinkStatus | null) => void;
  onComplete?: (status: PlatformLinkStatus) => void; onSessionCheck: () => void; onSessionExpired?: () => void;
}) {
  const link = useInsurancePlatformLink(onStatus, onSessionExpired);
  const [termsOpen, setTermsOpen] = useState(false);
  const [termsPage, setTermsPage] = useState(0);
  const mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const [nationality, setNationality] = useState(member.nationalityType ?? "DOMESTIC");
  const foreign = nationality === "FOREIGN";
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (link.busy || !link.data) return;
    const form = event.currentTarget;
    const values = new FormData(form);
    const input = { platformConsentAccepted: values.get("platformConsentAccepted") === "on", consentVersion: link.data.requiredConsentVersion,
      identity: { name: String(values.get("identityName") ?? ""), phone: String(values.get("identityPhone") ?? ""),
        identityNumber: String(values.get("identityNumber") ?? ""),
        nationalityType: member.nationalityType ?? nationality } };
    // 식별번호는 제출 즉시 입력창에서 지우고 부모 상태·브라우저 저장소·로그에 남기지 않는다.
    const number = form.elements.namedItem("identityNumber"); if (number instanceof HTMLInputElement) number.value = "";
    const status = await link.submit(input);
    if (mounted.current && status) onComplete?.(status);
    if (mounted.current && !status) {
      const consent = form.elements.namedItem("platformConsentAccepted"); if (consent instanceof HTMLInputElement) consent.checked = false;
    }
  }
  return <section className="insurance-platform-link" aria-label="농업 계정 연동">
    <h3>{agriworkName} 연동</h3>
    <button type="button" className="text-button" aria-expanded={termsOpen} onClick={() => setTermsOpen(value => !value)}>개인정보 처리·도농 연계 약관 자세히 보기</button>
    {termsOpen && <section className="platform-privacy-consent" aria-label="도농 연계 약관">
      <p className="fine">검토용 초안 v0.1 · 아래 문서는 현재 서버 동의 버전과 별도의 초안입니다.</p>
      <h4>{consentSections[termsPage].title}</h4>
      <div key={termsPage} className="privacy-consent-scroll" tabIndex={0} aria-label={consentSections[termsPage].title} dangerouslySetInnerHTML={{ __html: consentSections[termsPage].html.replace(/<h2[^>]*>[\s\S]*?<\/h2>/, "") }} />
      <nav className="privacy-consent-pager" aria-label="약관 항목 이동">
        <button type="button" disabled={termsPage === 0} onClick={() => setTermsPage(value => value - 1)}>← 이전</button>
        <span aria-live="polite">{termsPage + 1} / {consentSections.length}</span>
        <button type="button" disabled={termsPage === consentSections.length - 1} onClick={() => setTermsPage(value => value + 1)}>다음 →</button>
      </nav>
    </section>}
    {link.status === "loading" && <p role="status">연동 상태를 확인하고 있어요.</p>}
    {link.error && <p role="alert" className="farm-auth-error">{link.error.message}</p>}
    {link.error?.status === 401 || link.error?.status === 403 ?
      <button type="button" className="secondary" onClick={onSessionCheck}>보험 로그인 다시 확인</button> :
      link.status === "error" || link.error?.code === "CONSENT_VERSION_MISMATCH" ?
        <button type="button" className="secondary" disabled={link.busy} onClick={link.refresh}>연동 상태 다시 확인</button> : null}
    {link.status === "ready" && link.data && <>
      {link.data.linked && !link.data.consentRequired ? <>
        <p role="status">농업 계정 연동을 완료했어요.</p>
        <p>동의 시각: {consentTime.format(new Date(link.data.consentedAt!))} (GMT+9)</p>
        {onComplete && <button className="primary" type="button" onClick={() => onComplete(link.data!)}>확인하고 다음으로</button>}
      </> : <>
        {link.data.linked && <p role="status">연동 동의 내용이 변경되어 재동의가 필요해요.</p>}
        <p>본인 확인 후 농업 계정의 확정 근무·근무 조건·취소 기록을 보험 가입과 보상 심사에 사용해요.</p>
        <p className="fine">농업 플랫폼에 등록한 본인의 정보를 입력해 주세요. 계정 연동은 실제로 저장되며 보험 계약은 생성되지 않아요.</p>
        <form key={link.data.requiredConsentVersion} className="insurance-platform-form" method="post" onSubmit={submit} aria-busy={link.busy}>
          <fieldset disabled={link.busy || link.error?.code === "CONSENT_VERSION_MISMATCH" || link.error?.status === 401 || link.error?.status === 403}>
            <label>이름<input name="identityName" defaultValue={member.name} required maxLength={100} autoComplete="name" /></label>
            <label>전화번호<input name="identityPhone" type="tel" required maxLength={20} autoComplete="tel" placeholder="010-0000-0000" /></label>
            <label>내·외국인 구분{member.nationalityType ? <span>{foreign ? "외국인" : "내국인"}</span> :
              <select name="nationalityType" value={nationality} onChange={event => setNationality(event.target.value === "FOREIGN" ? "FOREIGN" : "DOMESTIC")}><option value="DOMESTIC">내국인</option><option value="FOREIGN">외국인</option></select>}</label>
            <label>{foreign ? "외국인등록번호" : "주민등록번호"}<input name="identityNumber" type="password" inputMode="numeric" autoComplete="off" required maxLength={14} placeholder="등록번호 13자리" /></label>
            <label className="check-row"><input type="checkbox" name="platformConsentAccepted" required />개인정보 수집·이용 및 {agriworkName} 근무 정보 조회에 동의합니다.</label>
            <p className="fine">동의 버전: {link.data.requiredConsentVersion}</p>
            <button className="primary" type="submit">{link.busy ? "본인 확인 중…" : "동의하고 본인 확인·연동"}</button>
          </fieldset>
        </form>
      </>}
      {link.error?.status !== 401 && link.error?.status !== 403 && link.error?.code !== "CONSENT_VERSION_MISMATCH" &&
        <button type="button" className="text-button" disabled={link.busy} onClick={link.refresh}>연동 상태 다시 확인</button>}
    </>}
  </section>;
}
