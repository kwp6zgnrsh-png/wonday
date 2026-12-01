import { useCallback } from "react";
import { getInsuranceProduct } from "./insuranceProductApi";
import type { InsuranceProductDetail as ProductDetail } from "./insuranceProductApi";
import { productPremium, productSaleTime, productWorkGroups } from "./insuranceProductPresentation";
import { useInsuranceProductQuery } from "./useInsuranceProductQuery";

export default function InsuranceProductDetail({ productId, onContinue }: {
  productId: number; onContinue: (detail: ProductDetail) => void;
}) {
  const load = useCallback((signal: AbortSignal) => getInsuranceProduct(productId, signal), [productId]);
  const query = useInsuranceProductQuery(load);
  if (query.status === "loading") return <p role="status">상품 상세를 불러오는 중이에요.</p>;
  if (query.status === "error") return <div className="insurance-product-feedback"><p role="alert">{query.error}</p>
    <button type="button" className="secondary" onClick={query.retry}>상품 상세 다시 불러오기</button></div>;
  const detail = query.data;
  const product = detail.product;
  return <div className="insurance-product-detail">
    <h3>{product.name}</h3>
    {product.description && <p>{product.description}</p>}
    <dl>
      <dt>보험료</dt><dd>{productPremium(product.premiumTerms)}</dd>
      <dt>판매 시작</dt><dd>{productSaleTime(product.salesStartAt)}</dd>
      <dt>판매 종료</dt><dd>{product.salesEndAt ? productSaleTime(product.salesEndAt) : "종료일 미정"}</dd>
      <dt>대상 작업군</dt><dd>{productWorkGroups(detail.eligibleWorkGroups)}</dd>
      <dt>약관 버전</dt><dd>{product.versionNo}</dd>
    </dl>
    <h4>상품 약관</h4>
    <p className="insurance-product-terms">{detail.termsText.trim() || "등록된 약관 내용이 없어요."}</p>
    <p className="fine">농업 계정 연동과 보험 가입은 실제로 저장됩니다. 이 화면에서는 보험료 결제가 진행되지 않아요.</p>
    <button type="button" className="primary" onClick={() => onContinue(detail)}>상품 가입하기 ↗</button>
  </div>;
}
