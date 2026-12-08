import { useCallback, useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import type { InsuranceSessionMember } from "../api/insuranceAuthApi";
import type { InsuranceContract } from "../api/insuranceContractApi";
import { getInsuranceProduct } from "../api/insuranceProductApi";
import { getPlatformLink } from "../api/insurancePlatformLinkApi";
import { productAnnualLimit, productCoveragePeriod, productInstallments, productPremiumLabel } from "../model/insuranceProductPresentation";
import { useInsuranceContractQuery } from "../hooks/useInsuranceContractQuery";
import { useInsuranceContractEnrollment } from "../hooks/useInsuranceContractEnrollment";
import InsuranceContractList from "./InsuranceContractList";
import WeatherTermsConsent from "./WeatherTermsConsent";
import { ConsentDocument } from "./PlatformPrivacyConsent";
import { productIntroduction } from "../model/insuranceProductCopy";

export default function InsuranceEnrollment({ productId, member, onCreated, onBrowseProducts, onLink, onSessionCheck, onSessionExpired }: {
  productId: number; member: InsuranceSessionMember; onCreated: (contract: InsuranceContract) => void;
  onBrowseProducts: () => void; onLink: () => void; onSessionCheck: () => void; onSessionExpired?: () => void;
}) {
  // 오래 열어 둔 상품·이전 동의 상태로 가입하지 않도록 최종 단계 진입 시 다시 조회한다.
  const loadProduct = useCallback((signal: AbortSignal) => getInsuranceProduct(productId, signal), [productId]);
  const loadLink = useCallback((signal: AbortSignal) => getPlatformLink(signal), []);
  // 상품 오류가 나도 연동 확인을 끝내 401을 처리한다. 화면 이탈·재조회는 각각의 요청을 취소한다.
  const productQuery = useInsuranceContractQuery(loadProduct, onSessionExpired);
  const linkQuery = useInsuranceContractQuery(loadLink, onSessionExpired);
  const query = productQuery.status === "error" ? productQuery : linkQuery.status === "error" ? linkQuery :
    productQuery.status === "ready" && linkQuery.status === "ready"
      ? { status: "ready" as const, data: { product: productQuery.data, link: linkQuery.data } }
      : { status: "loading" as const };
  function refresh() { productQuery.refresh(); linkQuery.refresh(); }
  const enrollment = useInsuranceContractEnrollment(onSessionExpired);
  const active = useRef(false);
  const [nationality, setNationality] = useState(member.nationalityType ?? "DOMESTIC");
  const [termsAccepted, setTermsAccepted] = useState(false);
  const [termsRevision, setTermsRevision] = useState(0);
  const [consentHost, setConsentHost] = useState<HTMLElement | null>(null);
  useEffect(() => { active.current = true; return () => { active.current = false; }; }, []);
  const consentMismatch = enrollment.error?.status === 409 && enrollment.error.code === "CONSENT_VERSION_MISMATCH" && !enrollment.error.outcomeUnknown;
  const reviewRequired = enrollment.error?.outcomeUnknown || enrollment.error?.status === 409 && !consentMismatch;
  const sessionError = enrollment.error?.status === 401 || enrollment.error?.status === 403;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (enrollment.busy || reviewRequired || consentMismatch || sessionError || query.status !== "ready" || !query.data.link.linked) return;
    const form = event.currentTarget; const values = new FormData(form);
    const input = { productVersionId: query.data.product.product.productVersionId, consentVersion: query.data.link.requiredConsentVersion,
      termsAccepted: termsAccepted && values.get("termsAccepted") === "on", platformConsentAccepted: values.get("platformConsentAccepted") === "on",
      identity: { name: String(values.get("identityName") ?? ""), phone: String(values.get("identityPhone") ?? ""),
        identityNumber: String(values.get("identityNumber") ?? ""), nationalityType: member.nationalityType ?? nationality } };
    // 가입 API는 본인정보를 다시 검증한다. 이전 연동의 등록번호를 보관·자동 입력하지 않는다.
    const number = form.elements.namedItem("identityNumber"); if (number instanceof HTMLInputElement) number.value = "";
    const contract = await enrollment.submit(input);
    if (!active.current) return;
    if (contract) onCreated(contract);
    else { setTermsAccepted(false); setTermsRevision(value => value + 1); for (const field of ["termsAccepted", "platformConsentAccepted"]) {
      const checkbox = form.elements.namedItem(field); if (checkbox instanceof HTMLInputElement) checkbox.checked = false;
    } }
  }
  if (query.status === "loading") return <p role="status">가입할 상품과 연동 상태를 다시 확인하고 있어요.</p>;
  if (query.status === "error") return <section className="insurance-enrollment"><p role="alert">{query.error}</p>
    <button className="secondary" onClick={refresh}>가입 정보 다시 조회</button>
    <button className="text-button" onClick={onSessionCheck}>보험 로그인 다시 확인</button>
    <button className="text-button" onClick={onBrowseProducts}>상품 목록으로</button></section>;
  const { product: detail, link } = query.data; const product = detail.product;
  if (!link.linked) return <section className="insurance-enrollment"><p role="alert">가입 전에 농업 계정 연동과 현재 동의를 확인해 주세요.</p>
    <button className="primary" onClick={onLink}>농업 계정 연동 다시 확인</button></section>;
  if (!detail.termsText.trim()) return <section className="insurance-enrollment"><p role="alert">가입 약관이 등록되지 않아 진행할 수 없어요.</p>
    <button className="secondary" onClick={onBrowseProducts}>상품 목록으로</button></section>;
  return <section className="insurance-enrollment" aria-label="실제 보험 가입">
    {consentHost && link.consentDocument && <ConsentDocument mode="read" document={link.consentDocument} host={consentHost} onClose={() => setConsentHost(null)} />}
    <h3>{product.name}</h3>
    {productIntroduction(product) && <p>{productIntroduction(product)}</p>}
    <dl className="enrollment-product-facts"><div className="enrollment-premium"><dt>보험료</dt><dd>{productPremiumLabel(product.premiumTerms)}</dd></div>
      {productInstallments(product.premiumTerms) && <div><dt>납입 일정</dt><dd>{productInstallments(product.premiumTerms)}</dd></div>}
      {productAnnualLimit(detail.payoutRules) && <div><dt>보험금 한도</dt><dd>{productAnnualLimit(detail.payoutRules)}</dd></div>}
      <div><dt>약관 버전</dt><dd>{product.versionNo}</dd></div>
      <div><dt>보장 기간</dt><dd>가입 즉시부터 한국 시간 기준 {productCoveragePeriod(product.coveragePeriod)}.<small>정확한 종료 시각은 가입 완료 후 계약에서 확인해 주세요.</small></dd></div></dl>
    <aside className="enrollment-before-joining" aria-label="가입 전 확인 사항"><h4>가입 전 확인해 주세요</h4>
    <p>아래 가입 버튼을 누르면 실제 보험 계약이 생성됩니다. 이 화면에서는 보험료 결제가 진행되지 않아요.</p>
    <p>프로젝트 상품은 최초 보험료 수령을 기다리지 않고 가입 완료 시각부터 보장이 시작돼요.</p>
    <p>도농 기상취소 기록으로 생성된 접수는 보험 앱의 ‘보험금 청구’에서 확인해 주세요. 자동 접수·승인은 실제 보험금 입금 완료와 구분돼요.</p>
    </aside>
    {enrollment.error && <p className="farm-auth-error" role="alert">{enrollment.error.message}</p>}
    {sessionError && <button className="secondary" onClick={onSessionCheck}>보험 로그인 다시 확인</button>}
    {consentMismatch ? <button className="secondary" onClick={() => { enrollment.reviewConsent(); refresh(); }}>동의 정보 다시 확인</button> : reviewRequired ? <>
      <p role="status">중복 가입을 막기 위해 먼저 내 계약을 확인해 주세요. 가입 요청은 자동으로 다시 보내지 않아요.</p>
      <InsuranceContractList onSessionCheck={onSessionCheck} onSessionExpired={onSessionExpired}/>
      <button className="secondary" onClick={onBrowseProducts}>상품 목록에서 다시 확인</button>
    </> : <form className="insurance-enrollment-form" method="post" onSubmit={submit} aria-busy={enrollment.busy}>
      <fieldset disabled={enrollment.busy || sessionError}>
        <h4>농업 플랫폼에 등록한 본인정보 재확인</h4>
        <label>이름<input name="identityName" defaultValue={member.name} required maxLength={100} autoComplete="name" /></label>
        <label>내·외국인 구분{member.nationalityType ? <input className="insurance-nationality-value" value={nationality === "FOREIGN" ? "외국인" : "내국인"} readOnly /> :
          <select name="nationalityType" value={nationality} onChange={event => setNationality(event.target.value === "FOREIGN" ? "FOREIGN" : "DOMESTIC")}><option value="DOMESTIC">내국인</option><option value="FOREIGN">외국인</option></select>}</label>
        <label>전화번호<input name="identityPhone" type="tel" required maxLength={20} autoComplete="tel" /></label>
        <label>{nationality === "FOREIGN" ? "외국인등록번호" : "주민등록번호"}<input name="identityNumber" type="password" inputMode="numeric" autoComplete="off" required maxLength={14} /></label>
        <WeatherTermsConsent key={`${product.productVersionId}:${detail.termsText}:${termsRevision}`} serverTerms={detail.termsText} onAccepted={setTermsAccepted} />
        <div className="enrollment-platform-consent">
          <label className="check-row"><input name="platformConsentAccepted" type="checkbox" required /><span>가입 확인을 위한 농업 근로자 정보 조회·연동에 동의합니다.</span></label>
          {link.consentDocument ? <button type="button" className="text-button enrollment-consent-view" aria-label="개인정보 처리·도농 연계 동의서 전체보기" aria-haspopup="dialog" onClick={event => setConsentHost(event.currentTarget.closest<HTMLElement>(".phone") ?? event.currentTarget.closest<HTMLElement>(".insurance-enrollment"))}>전체보기</button> : <p className="fine">동의서를 불러오지 못했어요. 연동 단계에서 다시 확인해 주세요.</p>}
        </div>
        <button className="primary" type="submit">{enrollment.busy ? "가입 처리 중…" : "약관에 동의하고 보험 가입"}</button>
      </fieldset>
    </form>}
  </section>;
}
