import { useCallback, useState } from "react";
import InsuranceTermsViewer from "./InsuranceTermsViewer";
import { productBenefit, productIntroduction } from "../model/insuranceProductCopy";
import { getInsuranceProduct } from "../api/insuranceProductApi";
import type { InsuranceProductDetail as ProductDetail } from "../api/insuranceProductApi";
import { productAnnualLimit, productInstallments, productPremiumLabel, productSaleTime, productWorkGroups } from "../model/insuranceProductPresentation";
import { useInsuranceProductQuery } from "../hooks/useInsuranceProductQuery";

export default function InsuranceProductDetail({ productId, onContinue }: {
  productId: number; onContinue: (detail: ProductDetail) => void;
}) {
  const load = useCallback((signal: AbortSignal) => getInsuranceProduct(productId, signal), [productId]);
  const query = useInsuranceProductQuery(load);
  const [acceptedTerms, setAcceptedTerms] = useState<string | null>(null);
  const [consentError, setConsentError] = useState(false);
  if (query.status === "loading") return <p role="status">상품 상세를 불러오는 중이에요.</p>;
  if (query.status === "error") return <div className="insurance-product-feedback"><p role="alert">{query.error}</p>
    <button type="button" className="secondary" onClick={query.retry}>상품 상세 다시 불러오기</button></div>;
  const detail = query.data;
  const product = detail.product;
  const installments = productInstallments(product.premiumTerms);
  const annualLimit = productAnnualLimit(detail.payoutRules);
  const workGroups = productWorkGroups(detail.eligibleWorkGroups).split(" · ");
  const workGroupLines = [
    ...["노지", "시설"].map(kind => {
      const tasks = workGroups.filter(group => group.startsWith(kind + " ")).map(group => group.slice(kind.length + 1));
      return tasks.length ? kind + " " + tasks.join(" · ") : null;
    }),
    ...workGroups.filter(group => !group.startsWith("노지 ") && !group.startsWith("시설 ")),
  ].filter((line): line is string => line !== null);
  return <div className="insurance-product-detail">
    <section className="product-detail-summary" aria-label="상품 소개">
    <h3>{product.name}</h3>
    {productIntroduction(product) && <p>{productIntroduction(product)}</p>}
    {productBenefit(product) && <p className="product-benefit">{productBenefit(product)}</p>}
    </section>
    <dl className="product-detail-facts" aria-label="상품 주요 정보">
      <div className="product-detail-row"><dt>보험료</dt><dd>{productPremiumLabel(product.premiumTerms)}</dd></div>
      {installments && <div className="product-detail-row"><dt>납입 일정</dt><dd>{installments.split(" · ").map(line => <span className="product-fact-line" key={line}>{line}</span>)}</dd></div>}
      {annualLimit && <div className="product-detail-row"><dt>보험금 한도</dt><dd><span className="product-fact-line product-limit-label">{annualLimit.slice(0, annualLimit.lastIndexOf(" "))}</span><span className="product-fact-line">{annualLimit.slice(annualLimit.lastIndexOf(" ") + 1)}</span></dd></div>}
      <div className="product-detail-row"><dt>판매 시작</dt><dd>{productSaleTime(product.salesStartAt)}</dd></div>
      <div className="product-detail-row"><dt>판매 종료</dt><dd>{product.salesEndAt ? productSaleTime(product.salesEndAt) : "종료일 미정"}</dd></div>
      <div className="product-detail-row"><dt>대상 작업군</dt><dd>{workGroupLines.map(group => <span className="product-fact-line product-work-group-line" key={group}>{group}</span>)}</dd></div>
      <div className="product-detail-row"><dt>약관 버전</dt><dd>{product.versionNo}</dd></div>
    </dl>
    <h4>상품 약관</h4>
    <InsuranceTermsViewer key={`${product.productVersionId}:${detail.termsText}`} terms={detail.termsText} onAccepted={accepted => {
      setAcceptedTerms(accepted ? `${product.productVersionId}:${detail.termsText}` : null); setConsentError(false);
    }} />
    {consentError && <p className="terms-consent-error" role="alert">모든 약관에 동의 체크를 해야 다음 단계로 진행할 수 있어요.</p>}
    <button type="button" className="primary" onClick={() => {
      if (!detail.termsText.trim() || acceptedTerms !== `${product.productVersionId}:${detail.termsText}`) { setConsentError(true); return; }
      onContinue(detail);
    }}>상품 가입하기 ↗</button>
  </div>;
}
