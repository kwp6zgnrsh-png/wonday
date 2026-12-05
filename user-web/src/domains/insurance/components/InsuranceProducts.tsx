import { useRef, useState } from "react";
import { getInsuranceProducts } from "../api/insuranceProductApi";
import type { InsuranceProduct } from "../api/insuranceProductApi";
import { productCardPremiumLabel } from "../model/insuranceProductPresentation";
import { productBenefit, productIntroduction } from "../model/insuranceProductCopy";
import { useInsuranceProductQuery } from "../hooks/useInsuranceProductQuery";

export default function InsuranceProducts({ onSelect }: { onSelect: (product: InsuranceProduct) => void }) {
  const track = useRef<HTMLDivElement>(null);
  const [active, setActive] = useState(0);
  const query = useInsuranceProductQuery(getInsuranceProducts);

  function moveTo(index: number) {
    const list = track.current;
    const card = list?.children[index];
    const first = list?.firstElementChild;
    if (!list || !card || !first) return;
    list.scrollTo({ left: card.getBoundingClientRect().left - first.getBoundingClientRect().left });
  }

  function updatePosition(list: HTMLDivElement) {
    const left = list.getBoundingClientRect().left;
    let nearest = 0;
    let distance = Infinity;
    Array.from(list.children).forEach((card, index) => {
      const gap = Math.abs(card.getBoundingClientRect().left - left);
      if (gap < distance) {
        distance = gap;
        nearest = index;
      }
    });
    setActive(nearest);
  }

  if (query.status !== "success") return <section className="insurance-products" aria-label="보험 상품">
    <h2>보험 상품</h2>
    {query.status === "loading" ? <p role="status">상품 목록을 불러오는 중이에요.</p> :
      <div className="insurance-product-feedback"><p role="alert">{query.error}</p>
        <button type="button" className="secondary" onClick={query.retry}>상품 목록 다시 불러오기</button></div>}
  </section>;
  const products = query.data;
  if (!products.length) return <section className="insurance-products" aria-label="보험 상품"><h2>보험 상품</h2>
    <p className="insurance-notice" role="status">현재 판매 중인 보험 상품이 없어요.</p></section>;
  return (
    <section className="insurance-products" aria-labelledby="insurance-products-title">
      <div className="product-heading">
        <h2 id="insurance-products-title">보험 상품</h2>
        <div className="product-controls">
          <span className="product-position" role="status" aria-label="현재 보험 상품">
            <strong>{active + 1}</strong> / {products.length}
          </span>
          <div className="product-arrows">
            <button type="button" aria-label="이전 상품" aria-controls="insurance-product-track"
              disabled={active === 0} onClick={() => moveTo(active - 1)}>
              <span aria-hidden="true">‹</span>
            </button>
            <button type="button" aria-label="다음 상품" aria-controls="insurance-product-track"
              disabled={active === products.length - 1} onClick={() => moveTo(active + 1)}>
              <span aria-hidden="true">›</span>
            </button>
          </div>
        </div>
      </div>
      <p className="product-intro">판매 중인 상품의 내용과 약관을 확인해 보세요.</p>
      <div className="product-carousel">
        <div id="insurance-product-track" className="product-track" ref={track}
          role="region" aria-label="좌우로 넘기는 보험 상품 목록" tabIndex={0}
          onScroll={(event) => updatePosition(event.currentTarget)}
          onKeyDown={(event) => {
            if (event.target !== event.currentTarget) return;
            const destinations: Partial<Record<string, number>> = {
              ArrowLeft: Math.max(0, active - 1),
              ArrowRight: Math.min(products.length - 1, active + 1),
              Home: 0,
              End: products.length - 1,
            };
            const target = destinations[event.key];
            if (target === undefined) return;
            event.preventDefault();
            moveTo(target);
          }}>
          {products.map((product, index) => (
            <article className={`card product ${index ? "mint" : "lavender"}`} key={product.id} aria-label={product.name}>
              <div className="product-card-top">
                <h3>{product.name.includes(" 기상취소") ? <>{product.name.slice(0, product.name.indexOf(" 기상취소"))}<br />{product.name.slice(product.name.indexOf(" 기상취소"))}</> : product.name}</h3>
                <span className="badge product-sale-badge">판매 중</span>
              </div>
              {productIntroduction(product) && <p className="product-description">{productIntroduction(product)}</p>}
              {productBenefit(product) && <p className="product-benefit">{productBenefit(product)}</p>}
              <p className="product-premium-amount">{productCardPremiumLabel(product.premiumTerms)}</p>
              <button className="primary" onClick={() => onSelect(product)}>
                상품 자세히 보기 <span aria-hidden="true">↗</span>
              </button>
            </article>
          ))}
        </div>
      </div>
    </section>
  );
}
