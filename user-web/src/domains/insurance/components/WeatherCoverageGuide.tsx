import { useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { coverageDailyWage, coverageRates, heatThresholds, rainWindThresholds, sixMonthPremiums, threeMonthPremiums } from "../model/weatherCoverageGuide";
import "../styles/WeatherCoverageGuide.css";

const won = (value: number) => value.toLocaleString("ko-KR") + "원";
const point = (value: number) => value.toFixed(1) + "점";
const exampleLines = (...lines: string[]) => lines.map((line, index) => <span className="coverage-guide-example-line" key={line}>{index > 0 && " "}{line}</span>);
function range(thresholds: readonly number[], index: number) {
  if (index === 0) return `${point(thresholds[0])} 미만`;
  if (index === 3) return `${point(thresholds[2])} 이상`;
  return <><span className="coverage-guide-range-line">{point(thresholds[index - 1])} 이상</span>{" "}<span className="coverage-guide-range-line">{point(thresholds[index])} 미만</span></>;
}

function GuideTable({ title, headers, rows, wide = false, columnWidths }: {
  title: string; headers: string[]; rows: ReactNode[][]; wide?: boolean; columnWidths?: string[];
}) {
  return <div className={`coverage-guide-table${wide ? " coverage-guide-table-wide" : ""}`} role="region" aria-label={`${title} 표`} tabIndex={0}>
    <table><caption>{title}</caption>
      {columnWidths && <colgroup>{columnWidths.map((width, index) => <col key={index} style={{ width }} />)}</colgroup>}
      <thead><tr>{headers.map(header => <th scope="col" key={header}>{header}</th>)}</tr></thead>
      <tbody>{rows.map((row, index) => <tr key={index}>{row.map((cell, column) => column === 0
        ? <th scope="row" key={column}>{cell}</th> : <td key={column}>{cell}</td>)}</tr>)}</tbody>
    </table>
  </div>;
}

function PremiumTable({ title, rows, annual = false }: { title: string; rows: readonly (readonly [string, string, number, number])[]; annual?: boolean }) {
  return <GuideTable title={title} columnWidths={annual ? ["24%", "32%", "22%", "22%"] : undefined} headers={["보장 시작 월", "보장기간", "기존 조건 보험료", "비용 조정 조건 보험료"]}
    rows={rows.map(([month, period, original, adjusted]) => [annual ? exampleLines("1~12월", "어느 달이든") : month, annual ? exampleLines("보장 시작일부터", "12개월") : period.includes("~다음 해") ? exampleLines(period.slice(0, period.indexOf("~") + 1), period.slice(period.indexOf("~") + 1)) : period, won(original), <strong>{won(adjusted)}</strong>])} />;
}

export default function WeatherCoverageGuide({ onClose }: { onClose: () => void }) {
  const [zoom, setZoom] = useState(100);
  const dialog = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    const siblings = [...(dialog.current?.parentElement?.children ?? [])].filter((node): node is HTMLElement => node instanceof HTMLElement && node !== dialog.current);
    const inertStates = siblings.map(node => node.inert);
    siblings.forEach(node => { node.inert = true; });
    dialog.current?.focus();
    return () => {
      siblings.forEach((node, index) => { node.inert = inertStates[index]; });
      previous?.focus();
    };
  }, []);
  return <div ref={dialog} className="consent-document-viewer coverage-guide-viewer" role="dialog" aria-modal="true"
    aria-labelledby="coverage-guide-title" tabIndex={-1} onKeyDown={event => {
      if (event.key === "Escape") { event.stopPropagation(); onClose(); }
      if (event.key !== "Tab") return;
      const nodes = dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled), [tabindex="0"]');
      if (!nodes?.length) return;
      const first = nodes[0], last = nodes[nodes.length - 1];
      if (event.shiftKey && (document.activeElement === first || document.activeElement === dialog.current)) { event.preventDefault(); last.focus(); }
      else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
    }}>
    <header>
      <button type="button" aria-label="보장 설명안 닫기" onClick={onClose}>×</button></header>
    <div className="consent-document-toolbar"><span>전체 문서</span><div>
      <button type="button" aria-label="문서 축소" disabled={zoom === 100} onClick={() => setZoom(value => value - 10)}>−</button>
      <output aria-live="polite">{zoom}%</output>
      <button type="button" aria-label="문서 확대" disabled={zoom === 150} onClick={() => setZoom(value => value + 10)}>＋</button>
    </div></div>
    <div className="consent-document-scroll" tabIndex={0} aria-label="농작업 기상취소 보장 가입 설명안 본문">
      <div className="consent-document-paper coverage-guide-paper" style={{ fontSize: 14 * zoom / 100 }}>
        <article><h1 id="coverage-guide-title">농작업 기상취소 보장 가입 설명안</h1><p className="coverage-guide-subtitle">보험약관</p>
          <section><h2>어떤 경우에 보험금을 받나요?</h2>
            <p>보장 대상인 예정 농작업이 기상 사유로 취소되고, 해당 사유의 기상지수가 지급 기준을 충족하면 보험금을 받습니다.</p>
            <p><strong>고용주가 취소 사유를 선택하면 그 사유에 해당하는 지수 하나로 계산합니다.</strong></p>
            <GuideTable title="취소 사유별 적용 기상지수" headers={["확인된 취소 사유", "적용하는 기상지수"]} rows={[["강수·강풍 관련 취소", "R1"], ["온열 관련 취소", "R2"]]} />
            <p>강수와 온열 조건이 동시에 발생하더라도 두 보험금을 합산하지 않습니다. 선택한 취소 사유에 해당하는 지수를 적용합니다.</p>
          </section>
          <section><h2>보험금 지급 기준표 — 가입자가 받는 금액</h2>
            <p>보험금은 <strong>가입 당시 약정한 보장 기준 일급 × 지급률</strong>로 계산합니다. 아래는 보장 기준 일급 <strong>142,300원</strong>인 경우의 <strong>보장 근로일 1일당 지급액</strong>입니다.</p>
            <GuideTable title="보장 근로일 1일당 보험금" headers={["지급 단계", "지급률", "1일 보험금"]}
              rows={coverageRates.map((rate, index) => [index === 0 ? "지급 기준 미충족" : `${index}단계`, `${rate}%`, <strong>{won(coverageDailyWage * rate / 100)}</strong>])} />
            <p>계약기간 중 지급 조건을 여러 차례 충족하면 각 보장 근로일의 보험금을 합산합니다. 실제 지급에는 계약의 보장 조건이 적용됩니다.</p>
            <h3>강수·강풍 사유로 취소한 경우 — R1 기준표</h3>
            <GuideTable title="R1 작업군별 지급 기준" wide headers={["작업군", "지급 없음", "30% 지급", "60% 지급", "90% 지급"]}
              rows={rainWindThresholds.map(({ group, thresholds }) => [<span className="coverage-guide-work-group">{group.split(" ").map((word, index) => <span key={index}>{index > 0 && " "}{word}</span>)}</span>, ...coverageRates.map((_, index) => range(thresholds, index))])} />
            <h3>온열 사유로 취소한 경우 — R2 기준표</h3><p>모든 작업군에 다음 기준을 적용합니다.</p>
            <GuideTable title="R2 지급 기준" headers={["R2 점수", "지급률", "일급 142,300원 기준 1일 보험금"]}
              rows={coverageRates.map((rate, index) => [range(heatThresholds, index), `${rate}%`, won(coverageDailyWage * rate / 100)])} />
            <h3>지급 예시</h3>
            <GuideTable title="취소 사례별 보험금" columnWidths={["43%", "33%", "24%"]} headers={["취소 사례", "적용 결과", "보험금"]} rows={[
              [exampleLines("노지 수확 작업이", "강수 사유로 취소되고", "R1이 68점"), "R1 2단계·60%", "85,380원"],
              [exampleLines("온열 사유로 취소되고", "R2가 95점"), "R2 2단계·60%", "85,380원"],
              [exampleLines("온열 사유로 취소되고", "R2가 99점"), "R2 3단계·90%", "128,070원"],
              [exampleLines("온열 사유로 취소됐지만", "R2가 89점"), exampleLines("선택 지수의", "지급 기준 미충족"), "0원"],
            ]} />
            <p>선택한 사유의 지수가 기준 미만이면 다른 지수가 높더라도 바꾸어 적용하지 않습니다. 필요한 기상자료나 취소 사실을 확인할 수 없으면 확인이 끝날 때까지 판정을 보류합니다.</p>
          </section>
          <section><h2>보험료 계산 조건 비교</h2><p>보험료는 보장을 받기 위해 가입자가 내는 금액입니다.</p>
            <GuideTable title="기존 조건과 비용 조정 조건 비교" headers={["구분", "기존 계산 조건", "비용 조정 계산 조건"]} rows={[
              ["사업비율", "보험료의 15%", "보험료의 10%"], ["위험 할증", "기대 보험금의 20%", "기대 보험금의 15%"],
              ["계산식", exampleLines("기대 보험금", "× 1.20", "÷ 0.85"), exampleLines("기대 보험금", "× 1.15", "÷ 0.90")],
              ["올림 전 보험료 비교", "100%", "약 90.5%"], ["보험금 지급률", "30%·60%·90%", "동일"],
            ]} />
            <p>비용 조정 조건에서는 올림 전 보험료가 <strong>약 9.5% 낮아집니다.</strong> 보험금 지급 기준과 금액은 같습니다.</p>
          </section>
          <section><h2>보험료 예시표 — 가입자가 내는 계약기간 전체 금액</h2>
            <p>아래는 다음 조건으로 산출한 <strong>가입 설명용 예시 보험료</strong>입니다.</p>
            <ul><li>보장 기준 일급 <strong>142,300원</strong></li><li>매월 예정 근로일 <strong>15일</strong></li><li>6개 작업군을 동일 비중으로 가정</li><li>2024~2025년 기상자료 사용</li><li>기상 기준 발동 시 보장 대상 작업 취소확률 <strong>50% 가정</strong></li><li>고정비·기관 지원금 미반영</li><li>최종 보험료는 <strong>1,000원 단위 올림</strong></li></ul>
            <p>실제 가입 견적은 근로지역·작업군·예정 근로일·약정 일급 등 확정된 계약 조건에 따라 달라질 수 있습니다.</p>
            <h3>3개월 계약 보험료 예시 — 총 45근로일 보장</h3><p className="coverage-guide-notice"><strong>월 납입액이 아닌 3개월 계약 전체 보험료입니다.</strong></p>
            <PremiumTable title="3개월 계약 보험료 예시" rows={threeMonthPremiums} />
            <h3>6개월 계약 보험료 예시 — 총 90근로일 보장</h3><p className="coverage-guide-notice"><strong>월 납입액이 아닌 6개월 계약 전체 보험료입니다.</strong></p>
            <PremiumTable title="6개월 계약 보험료 예시" rows={sixMonthPremiums} />
            <h3>1년 계약 보험료 예시 — 총 180근로일 보장</h3><p className="coverage-guide-notice"><strong>월 납입액이 아닌 1년 계약 전체 보험료입니다.</strong></p>
            <PremiumTable title="1년 계약 보험료 예시" annual rows={[["1~12월 어느 달이든", "보장 시작일부터 12개월", 99000, 90000]]} />
            <p>이번 계산에서는 매월 같은 근로일과 작업 구성을 적용하므로 1년 계약의 예시 보험료가 같습니다.</p>
          </section>
          <section><h2>가입 전 확인할 내용</h2>
            <ul><li><strong>보험료는 내는 돈</strong>, <strong>보험금은 지급 조건을 충족했을 때 받는 돈</strong>입니다.</li><li>계약기간 동안 지급 조건을 충족하지 않으면 보험금이 지급되지 않을 수 있습니다.</li><li>보장 기준 일급이 달라지면 실제 보험금도 달라집니다.</li><li>부분 중단, 대체 작업, 임금이 지급된 취소, 중복 청구, 중도 해지 등은 확정된 계약 조건에 따라 안내해야 합니다.</li></ul>
            <p className="coverage-guide-notice">현재 표는 실제 취소율과 운영비로 확정한 판매 요율이 아닙니다. 특히 봄·겨울의 낮은 예시 보험료는 자료기간이 짧고 고정비가 반영되지 않은 영향을 받으므로, 실제 가입 견적과 구분해 안내합니다.</p>
          </section>
        </article>
      </div>
    </div>
    <footer><button type="button" className="primary" onClick={onClose}>확인하고 돌아가기</button></footer>
  </div>;
}
