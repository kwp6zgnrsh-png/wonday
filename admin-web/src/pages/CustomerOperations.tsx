import { useEffect, useRef, useState } from "react";
import {
  Badge,
  DetailHeader,
  Empty,
  Facts,
  Notice,
  Search,
  SectionHead,
} from "../components/ui";
import Icon from "../components/Icon";
import { preparationLabels, reasonLabels } from "../demo/fixtures";
import { canApprove, stageLabels } from "../demo/workflow";
import type { CaseAction, ReviewCase } from "../demo/workflow";
import type { Page } from "../demo/types";
import {
  dateTime,
  money,
  stationFor,
  timeFormatter,
} from "../lib/presentation";

type Navigate = (page: Page, id?: number) => void;
type Props = {
  cases: ReviewCase[];
  selected: number | null;
  navigate: Navigate;
};
export function CaseBadge({ item }: { item: ReviewCase }) {
  const status = stageLabels[item.stage];
  return <Badge tone={status.tone}>{status.label}</Badge>;
}

export function OperationsDashboard({
  cases,
  navigate,
}: Omit<Props, "selected">) {
  const ready = cases.filter(canApprove);
  const waiting = cases.filter((item) => item.stage === "APPROVED");
  const pending = cases.filter(
    (item) => item.stage === "REVIEWING" && !canApprove(item),
  );
  return (
    <>
      <div className="dashboard-intro">
        <div>
          <h2>지금 처리할 업무</h2>
          <p>심사할 접수와 지급 대기 건부터 확인하세요.</p>
        </div>
        <button className="secondary" onClick={() => navigate("customers")}>
          고객 찾기
        </button>
      </div>
      <div className="metrics">
        {[
          ["승인 검토 가능", ready.length, "claims"],
          ["지급 대기", waiting.length, "payments"],
          ["자료 확인 필요", pending.length, "claims"],
          [
            "전체 고객",
            new Set(cases.map((item) => item.claim.memberId)).size,
            "customers",
          ],
        ].map(([label, count, page]) => (
          <button
            className="metric"
            key={label}
            onClick={() => navigate(page as Page)}
          >
            <span className="metric-label">{label}</span>
            <strong>
              {count}
              <small>{page === "customers" ? "명" : "건"}</small>
            </strong>
          </button>
        ))}
      </div>
      <div className="dashboard-columns">
        <section className="panel">
          <SectionHead
            title="심사할 접수"
            description="계약·취소 근거와 예시 분석 결과를 검토하세요."
          />
          {ready.length ? (
            ready.map((item) => (
              <button
                className="work-queue"
                key={item.claim.id}
                onClick={() => navigate("claims", item.claim.id)}
              >
                <span className="avatar">{item.claim.memberName[0]}</span>
                <span>
                  <strong>
                    {item.claim.memberName} · 접수 #{item.claim.id}
                  </strong>
                  <small>
                    {reasonLabels[item.claim.reason]} · 예시 산정액{" "}
                    {money(item.assessment!.amount)}
                  </small>
                </span>
                <CaseBadge item={item} />
              </button>
            ))
          ) : (
            <Empty
              title="승인 검토할 접수가 없어요"
              description="자료가 준비되면 이곳에 표시합니다."
            />
          )}
        </section>
        <section className="panel">
          <SectionHead
            title="지급할 접수"
            description="승인된 금액과 대상을 다시 확인해 주세요."
          />
          {waiting.length ? (
            waiting.map((item) => (
              <button
                className="work-queue"
                key={item.claim.id}
                onClick={() => navigate("payments", item.claim.id)}
              >
                <span className="avatar">{item.claim.memberName[0]}</span>
                <span>
                  <strong>
                    {item.claim.memberName} · {money(item.assessment!.amount)}
                  </strong>
                  <small>접수 #{item.claim.id} · 모의 지급 가능</small>
                </span>
              </button>
            ))
          ) : (
            <Empty
              title="지급 대기 건이 없어요"
              description="심사에서 승인한 접수가 표시됩니다."
            />
          )}
        </section>
      </div>
      <section className="panel workflow-attention">
        <SectionHead
          title="자료 확인이 필요한 접수"
          description="자료 부족을 반려나 위험지수 0으로 처리하지 않습니다."
        />
        {cases
          .filter((item) => item.stage === "REVIEWING" && !canApprove(item))
          .map((item) => (
            <button
              className="work-queue"
              key={item.claim.id}
              onClick={() => navigate("claims", item.claim.id)}
            >
              <span>
                <strong>
                  {item.claim.memberName} · #{item.claim.id}
                </strong>
                <small>
                  근무일 {item.claim.workDate} · {reasonLabels[item.claim.reason]}
                </small>
              </span>
              <Badge tone="amber">
                {preparationLabels[item.claim.preparation].label}
              </Badge>
            </button>
          ))}
      </section>
    </>
  );
}

export function Customers({ cases, selected, navigate }: Props) {
  const [query, setQuery] = useState("");
  const customers = Array.from(
    new Map(cases.map((item) => [item.claim.memberId, item.claim])).values(),
  );
  const shown = customers.filter((customer) =>
    `${customer.memberName} ${customer.memberId}`.includes(query.trim()),
  );
  const customer = customers.find((item) => item.memberId === selected);
  const related = cases.filter((item) => item.claim.memberId === selected);
  return (
    <div className={`workflow-layout ${selected ? "detail-view" : ""}`}>
      {!selected && (
        <section className="panel">
          <SectionHead
            title="고객 목록"
            description="고객별 계약·보상 진행 상황을 함께 확인하세요."
          />
          <div className="table-toolbar">
            <Search
              label="고객 검색"
              value={query}
              onChange={setQuery}
              placeholder="고객 이름 또는 회원 ID"
            />
          </div>
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>고객</th>
                  <th>계약</th>
                  <th>보상 접수</th>
                  <th>모의 지급 누계</th>
                </tr>
              </thead>
              <tbody>
                {shown.map((person) => {
                  const records = cases.filter(
                    (item) => item.claim.memberId === person.memberId,
                  );
                  return (
                    <tr
                      key={person.memberId}
                      className={
                        selected === person.memberId ? "selected-row" : ""
                      }
                    >
                      <td>
                        <button
                          className="table-link"
                          onClick={() => navigate("customers", person.memberId)}
                        >
                          <strong>{person.memberName}</strong>
                          <small>회원 #{person.memberId}</small>
                        </button>
                      </td>
                      <td>
                        {
                          new Set(records.map((item) => item.claim.contractId))
                            .size
                        }
                        건
                      </td>
                      <td>{records.length}건</td>
                      <td>
                        {money(
                          records
                            .filter((item) => item.stage === "PAID")
                            .reduce(
                              (sum, item) => sum + item.assessment!.amount,
                              0,
                            ),
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          {!shown.length && <Empty />}
          <div className="table-footer">예시 고객 {shown.length}명</div>
        </section>
      )}
      {selected &&
        (customer ? (
          <aside className="panel detail-panel">
            <DetailHeader
              title={`${customer.memberName} 고객`}
              eyebrow={`고객 #${customer.memberId}`}
              onClose={() => navigate("customers")}
            />
            <div className="detail-content">
              <h3>고객별 업무 현황</h3>
              <Facts
                items={[
                  ["회원 ID", `#${customer.memberId}`],
                  [
                    "진행 중인 접수",
                    `${related.filter((item) => ["REVIEWING", "APPROVED"].includes(item.stage)).length}건`,
                  ],
                  [
                    "모의 지급 완료",
                    `${related.filter((item) => item.stage === "PAID").length}건`,
                  ],
                ]}
              />
              <div className="divider" />
              <h3>가입 계약</h3>
              {related.map((item) => (
                <button
                  className="customer-record"
                  key={item.claim.contractId}
                  onClick={() => navigate("contracts", item.claim.contractId)}
                >
                  <strong>{item.claim.productName}</strong>
                  <small>계약 #{item.claim.contractId} · 계약 보기</small>
                </button>
              ))}
              <div className="divider" />
              <h3>보상 접수·지급 이력</h3>
              {related.map((item) => (
                <div className="customer-record" key={item.claim.id}>
                  <button
                    className="text-button"
                    onClick={() => navigate("claims", item.claim.id)}
                  >
                    접수 #{item.claim.id} 심사 상세{" "}
                  </button>
                  <CaseBadge item={item} />
                  <small>
                    {item.claim.workDate} · {reasonLabels[item.claim.reason]}
                  </small>
                  {item.stage === "PAID" && (
                    <>
                      <strong>
                        {money(item.assessment!.amount)} · 모의 지급
                      </strong>
                      <small>{dateTime(item.paidAt!)}</small>
                    </>
                  )}
                </div>
              ))}
            </div>
          </aside>
        ) : (
          <Missing close={() => navigate("customers")} />
        ))}
    </div>
  );
}

export function Contracts({ cases, selected, navigate }: Props) {
  const [query, setQuery] = useState("");
  const contracts = Array.from(
    new Map(cases.map((item) => [item.claim.contractId, item])).values(),
  );
  const shown = contracts.filter((item) =>
    `${item.claim.contractId} ${item.claim.memberName}`.includes(query.trim()),
  );
  const current = contracts.find((item) => item.claim.contractId === selected);
  return (
    <>
      <div className={`workflow-layout ${selected ? "detail-view" : ""}`}>
        {!selected && (
          <section className="panel">
            <SectionHead
              title="가입 계약"
              description="고객과 계약에 연결된 보상 접수를 확인하세요."
            />
            <div className="table-toolbar">
              <Search
                label="계약 검색"
                value={query}
                onChange={setQuery}
                placeholder="계약 ID 또는 고객 이름"
              />
            </div>
            <div className="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>계약</th>
                    <th>고객</th>
                    <th>상품</th>
                    <th>보장 기간</th>
                    <th>상태</th>
                  </tr>
                </thead>
                <tbody>
                  {shown.map((item) => (
                    <tr key={item.claim.contractId}>
                      <td>
                        <button
                          className="table-link"
                          onClick={() =>
                            navigate("contracts", item.claim.contractId)
                          }
                        >
                          계약 #{item.claim.contractId}
                        </button>
                      </td>
                      <td>{item.claim.memberName}</td>
                      <td>{item.claim.productName}</td>
                      <td>2026.11.01 – 2027.01.31</td>
                      <td>
                        <Badge tone="green">보장 중 · 예시</Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {!shown.length && <Empty />}
          </section>
        )}
        {selected &&
          (current ? (
            <aside className="panel detail-panel">
              <DetailHeader
                title={`계약 #${selected}`}
                eyebrow="계약 상세"
                onClose={() => navigate("contracts")}
              />
              <div className="detail-content">
                <Facts
                  items={[
                    ["고객", current.claim.memberName],
                    ["상품", current.claim.productName],
                    [
                      "보장 기간 · GMT+9",
                      "2026.11.01 00:00부터 2027.02.01 00:00 직전",
                    ],
                    ["약정 버전", "v1 · 시연용"],
                  ]}
                />
                <div className="divider" />
                <button
                  className="secondary full-width"
                  onClick={() => navigate("customers", current.claim.memberId)}
                >
                  고객 상세 보기
                </button>
                {cases
                  .filter((item) => item.claim.contractId === selected)
                  .map((item) => (
                    <button
                      className="customer-record"
                      key={item.claim.id}
                      onClick={() => navigate("claims", item.claim.id)}
                    >
                      <strong>보상 접수 #{item.claim.id}</strong>
                      <CaseBadge item={item} />
                    </button>
                  ))}
              </div>
            </aside>
          ) : (
            <Missing close={() => navigate("contracts")} />
          ))}
      </div>
    </>
  );
}

function Missing({ close }: { close: () => void }) {
  return (
    <section className="panel">
      <Empty
        title="자료를 찾을 수 없어요"
        description="시안에 없는 ID입니다."
        action={
          <button className="secondary" onClick={close}>
            목록으로
          </button>
        }
      />
    </section>
  );
}

export function CaseHistoryView({ item }: { item: ReviewCase }) {
  return (
    <ol className="timeline">
      {[...item.history].reverse().map((event, index) => (
        <li key={`${event.at}-${index}`}>
          <span className="timeline-point" />
          <div>
            <strong>{event.action}</strong>
            <time>
              {dateTime(event.at)} · {event.actor}
            </time>
            <p>{event.reason}</p>
          </div>
        </li>
      ))}
    </ol>
  );
}

function ReviewDetail({
  item,
  navigate,
  act,
}: {
  item: ReviewCase;
  navigate: Navigate;
  act: (item: ReviewCase, action: CaseAction) => void;
}) {
  const [tab, setTab] = useState("review");
  const claim = item.claim;
  const station = stationFor(claim.stationCode);
  return (
    <section className="panel review-page">
      <DetailHeader
        title={`${claim.memberName} · 접수 #${claim.id}`}
        eyebrow="보상 심사 상세"
        onClose={() => navigate("claims")}
      />
      <div className="detail-badges">
        <CaseBadge item={item} />
        <span className="review-subtitle">
          근무일 {claim.workDate} · {reasonLabels[claim.reason]}
        </span>
      </div>
      <nav className="detail-tabs" aria-label="심사 상세 항목">
        <button
          className={tab === "review" ? "active" : ""}
          aria-current={tab === "review" ? "page" : undefined}
          onClick={() => setTab("review")}
        >
          심사 검토
        </button>
        <button
          className={tab === "history" ? "active" : ""}
          aria-current={tab === "history" ? "page" : undefined}
          onClick={() => setTab("history")}
        >
          처리 이력
        </button>
      </nav>
      {tab === "history" ? (
        <div className="detail-content">
          <CaseHistoryView item={item} />
        </div>
      ) : (
        <div className="review-workspace">
          <div className="review-evidence">
            <section className="review-section">
              <div className="review-section-title">
                <h3>고객·계약</h3>
                <button
                  className="text-button"
                  onClick={() => navigate("customers", claim.memberId)}
                >
                  고객 상세
                </button>
              </div>
              <Facts
                items={[
                  ["고객", claim.memberName],
                  ["가입 상품", claim.productName],
                  [
                    "계약",
                    <button
                      className="text-button"
                      onClick={() => navigate("contracts", claim.contractId)}
                    >
                      계약 #{claim.contractId} 보기
                    </button>,
                  ],
                ]}
              />
            </section>
            <section className="review-section">
              <h3>근무·취소 근거</h3>
              <Facts
                items={[
                  ["근무일", claim.workDate],
                  [
                    "근무 시간",
                    `${timeFormatter.format(new Date(claim.startAt))} – ${timeFormatter.format(new Date(claim.endAt))} · GMT+9`,
                  ],
                  ["작업지", claim.location],
                  ["작물 / 작업", `${claim.crop} / ${claim.workType}`],
                  ["약정 일당", money(claim.dailyWage)],
                  ["취소 시각", dateTime(claim.cancelledAt)],
                  ["취소 사유", claim.reasonDetail],
                ]}
              />
            </section>
            <section className="review-section">
              <h3>기상 근거</h3>
              {station ? (
                <Facts
                  items={[
                    ["관측소", `${station.name} · ${station.code}`],
                    [
                      "근무지와 거리",
                      claim.distanceMeters === null
                        ? "미확보"
                        : `${(claim.distanceMeters / 1000).toFixed(2)} km · 예시`,
                    ],
                  ]}
                />
              ) : (
                <Notice tone="amber">
                  근무 좌표가 없어 관측소를 선정하지 못했습니다.
                </Notice>
              )}
              <p className="supporting-copy">
                {item.assessment
                  ? "관측 자료 확보를 가정한 예시입니다. 실제 관측값과 분석 구간은 API 연결 후 표시합니다."
                  : preparationLabels[claim.preparation].description}
              </p>
              <button
                className="text-button"
                onClick={() => navigate("weather")}
              >
                기상 수집 상태 확인
              </button>
            </section>
          </div>
          <aside
            className="review-decision"
            aria-label="분석 결과 및 심사 결정"
          >
            <h3>분석 결과·산정 금액</h3>
            {item.assessment ? (
              <>
                <div className="score-summary">
                  <span>{item.assessment.model} 위험지수</span>
                  <strong>
                    {item.assessment.score}
                    <small> / 100</small>
                  </strong>
                </div>
                <div className="amount-summary">
                  <span>예시 산정액</span>
                  <strong>{money(item.assessment.amount)}</strong>
                </div>
                <p className="supporting-copy">
                  시연용 점수·금액이며 실제 산정 결과가 아닙니다.
                </p>
              </>
            ) : (
              <>
                <div className="amount-summary">
                  <span>분석 결과 / 산정 금액</span>
                  <strong>확인 대기</strong>
                </div>
                <Notice tone="amber">
                  {preparationLabels[claim.preparation].label} · 자료가 준비되면
                  승인할 수 있습니다.
                </Notice>
              </>
            )}
            <div className="decision-section">
              <h3>심사 결정</h3>
              {item.stage === "REVIEWING" ? (
                <>
                  <p className="supporting-copy">
                    근거와 금액을 확인한 뒤 처리 사유를 남겨 주세요.
                  </p>
                  <div className="review-actions">
                    <button
                      className="secondary"
                      onClick={() => act(item, "REJECT")}
                    >
                      반려 검토
                    </button>
                    <button
                      className="primary"
                      disabled={!canApprove(item)}
                      onClick={() => act(item, "APPROVE")}
                    >
                      승인 검토
                    </button>
                  </div>
                  <p className="action-hint">
                    승인 후 지급 관리에서 모의 지급을 진행합니다.
                  </p>
                </>
              ) : (
                <>
                  <Notice tone={stageLabels[item.stage].tone}>
                    {item.stage === "APPROVED"
                      ? "승인 완료 · 모의 지급을 진행해 주세요."
                      : item.stage === "PAID"
                        ? "모의 지급이 완료되었습니다."
                        : "반려 사유는 처리 이력에서 확인할 수 있습니다."}
                  </Notice>
                  {["APPROVED", "PAID"].includes(item.stage) && (
                    <button
                      className="primary full-width"
                      onClick={() => navigate("payments", claim.id)}
                    >
                      지급 관리로 이동
                    </button>
                  )}
                </>
              )}
            </div>
          </aside>
        </div>
      )}
    </section>
  );
}

export function Reviews({
  cases,
  selected,
  navigate,
  act,
}: Props & { act: (item: ReviewCase, action: CaseAction) => void }) {
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState("ALL");
  const shown = cases.filter(
    (item) =>
      `${item.claim.id} ${item.claim.memberName}`.includes(query.trim()) &&
      (filter === "ALL" || filter === "READY"
        ? filter !== "READY" || canApprove(item)
        : item.stage === filter),
  );
  const current = cases.find((item) => item.claim.id === selected);
  return (
    <>
      <div className={`workflow-layout ${selected ? "detail-view" : ""}`}>
        {!selected && (
          <section className="panel">
            <SectionHead
              title="보상 심사 목록"
              description="고객과 취소 근거를 확인하고 예시 분석 결과를 검토하세요."
            />
            <div className="table-toolbar">
              <Search
                label="심사 검색"
                value={query}
                onChange={setQuery}
                placeholder="고객 이름 또는 접수 ID"
              />
              <label className="select-field">
                <span className="sr-only">심사 상태 필터</span>
                <select
                  value={filter}
                  onChange={(event) => setFilter(event.target.value)}
                >
                  <option value="ALL">전체 상태</option>
                  <option value="READY">승인 검토 가능</option>
                  {Object.entries(stageLabels).map(([value, label]) => (
                    <option key={value} value={value}>
                      {label.label}
                    </option>
                  ))}
                </select>
              </label>
            </div>
            <div className="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>접수 / 고객</th>
                    <th>사유</th>
                    <th>자료·분석</th>
                    <th>예시 산정액</th>
                    <th>처리 상태</th>
                  </tr>
                </thead>
                <tbody>
                  {shown.map((item) => (
                    <tr
                      key={item.claim.id}
                      className={
                        selected === item.claim.id ? "selected-row" : ""
                      }
                    >
                      <td>
                        <button
                          className="table-link"
                          onClick={() => navigate("claims", item.claim.id)}
                        >
                          <strong>
                            #{item.claim.id} {item.claim.memberName}
                          </strong>
                          <small>{item.claim.workDate}</small>
                        </button>
                      </td>
                      <td>{reasonLabels[item.claim.reason]}</td>
                      <td>
                        {item.assessment ? (
                          <Badge tone="green">예시 결과 준비</Badge>
                        ) : (
                          <Badge tone="amber">
                            {preparationLabels[item.claim.preparation].label}
                          </Badge>
                        )}
                      </td>
                      <td>
                        {item.assessment
                          ? money(item.assessment.amount)
                          : "미산정"}
                      </td>
                      <td>
                        <CaseBadge item={item} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {!shown.length && <Empty />}
          </section>
        )}
        {selected &&
          (current ? (
            <ReviewDetail
              key={current.claim.id}
              item={current}
              navigate={navigate}
              act={act}
            />
          ) : (
            <Missing close={() => navigate("claims")} />
          ))}
      </div>
    </>
  );
}

export function Payments({
  cases,
  selected,
  navigate,
  act,
}: Props & { act: (item: ReviewCase, action: CaseAction) => void }) {
  const [filter, setFilter] = useState("ALL");
  const [query, setQuery] = useState("");
  const eligible = cases.filter((item) =>
    ["APPROVED", "PAID"].includes(item.stage),
  );
  const shown = eligible.filter(
    (item) =>
      (filter === "ALL" || item.stage === filter) &&
      `${item.claim.id} ${item.claim.memberName}`.includes(query.trim()),
  );
  const current = eligible.find((item) => item.claim.id === selected);
  return (
    <>
      <div className={`workflow-layout ${selected ? "detail-view" : ""}`}>
        {!selected && (
          <section className="panel">
            <SectionHead
              title="지급 관리"
              description="심사에서 승인한 건만 지급 대상으로 표시합니다."
            />
            <div className="table-toolbar">
              <Search
                label="지급 검색"
                value={query}
                onChange={setQuery}
                placeholder="고객 이름 또는 접수 ID"
              />
              <label className="select-field">
                <span className="sr-only">지급 상태 필터</span>
                <select
                  value={filter}
                  onChange={(event) => setFilter(event.target.value)}
                >
                  <option value="ALL">전체 지급 건</option>
                  <option value="APPROVED">지급 대기</option>
                  <option value="PAID">모의 지급 완료</option>
                </select>
              </label>
            </div>
            <div className="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>대상 고객 / 접수</th>
                    <th>승인 금액 · 예시</th>
                    <th>상태</th>
                    <th>지급 시각</th>
                  </tr>
                </thead>
                <tbody>
                  {shown.map((item) => (
                    <tr key={item.claim.id}>
                      <td>
                        <button
                          className="table-link"
                          onClick={() => navigate("payments", item.claim.id)}
                        >
                          <strong>{item.claim.memberName}</strong>
                          <small>접수 #{item.claim.id}</small>
                        </button>
                      </td>
                      <td>{money(item.assessment!.amount)}</td>
                      <td>
                        <CaseBadge item={item} />
                      </td>
                      <td>{item.paidAt ? dateTime(item.paidAt) : "지급 전"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {!shown.length && (
              <Empty
                title="표시할 지급 건이 없어요"
                description="보상 심사에서 승인하면 지급 대기 건으로 표시됩니다."
              />
            )}
          </section>
        )}
        {selected &&
          (current ? (
            <aside className="panel detail-panel">
              <DetailHeader
                title={`${current.claim.memberName} · 지급 상세`}
                eyebrow={`지급 상세 · 접수 #${current.claim.id}`}
                onClose={() => navigate("payments")}
              />
              <div className="detail-content">
                <CaseBadge item={current} />
                <div className="review-result">
                  <div>
                    <span>승인 금액 · 예시</span>
                    <strong>{money(current.assessment!.amount)}</strong>
                  </div>
                </div>
                <Facts
                  items={[
                    ["고객", current.claim.memberName],
                    ["계약", `#${current.claim.contractId}`],
                    ["지급 방식", "모의 지급 · 실제 계좌 사용 안 함"],
                    [
                      "지급 시각",
                      current.paidAt ? dateTime(current.paidAt) : "지급 전",
                    ],
                  ]}
                />
                <div className="divider" />
                {current.stage === "APPROVED" ? (
                  <button
                    className="primary full-width"
                    onClick={() => act(current, "PAY")}
                  >
                    모의 지급 진행
                  </button>
                ) : (
                  <Notice tone="green">
                    모의 지급이 완료되어 다시 지급할 수 없습니다.
                  </Notice>
                )}
                <button
                  className="secondary full-width customer-record"
                  onClick={() => navigate("customers", current.claim.memberId)}
                >
                  고객 이력에서 확인
                </button>
                <button
                  className="text-button"
                  onClick={() => navigate("claims", current.claim.id)}
                >
                  심사 근거 보기
                </button>
                <div className="divider" />
                <h3>처리 이력</h3>
                <CaseHistoryView item={current} />
              </div>
            </aside>
          ) : (
            <Missing close={() => navigate("payments")} />
          ))}
      </div>
    </>
  );
}

export function DecisionDialog({
  item,
  action,
  close,
  confirm,
}: {
  item: ReviewCase;
  action: CaseAction;
  close: () => void;
  confirm: (reason: string) => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [reason, setReason] = useState("");
  const [checked, setChecked] = useState(false);
  useEffect(() => {
    const element = dialog.current!;
    element.showModal();
    return () => element.close();
  }, []);
  const title =
    action === "APPROVE"
      ? "접수 승인"
      : action === "REJECT"
        ? "접수 반려"
        : "모의 지급";
  return (
    <dialog
      ref={dialog}
      className="confirm-dialog"
      aria-labelledby="decision-title"
      onCancel={close}
    >
      <div className="dialog-heading">
        <Badge tone="blue">시연 전용</Badge>
        <button
          className="icon-button"
          aria-label="처리 확인 닫기"
          onClick={close}
        >
          <Icon name="close" />
        </button>
      </div>
      <h2 id="decision-title">{title} 확인</h2>
      <p>
        {item.claim.memberName} · 접수 #{item.claim.id}
      </p>
      {action !== "REJECT" && (
        <div className="decision-amount">
          {money(item.assessment!.amount)} <small>예시 금액</small>
        </div>
      )}
      <Notice>
        {action === "APPROVE"
          ? "승인하면 지급 대기로 이동합니다. 이 단계에서 지급되지는 않습니다."
          : action === "REJECT"
            ? "반려 사유가 고객별 접수 이력에 남습니다. 고객에게 실제 알림은 보내지 않습니다."
            : "화면의 지급 상태와 이력만 변경합니다. 실제 계좌나 은행 송금은 사용하지 않습니다."}
      </Notice>
      <label className="decision-label">
        {action === "PAY" ? "처리 메모" : "처리 사유"}
        <textarea
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          rows={3}
          maxLength={500}
          placeholder="확인한 내용과 처리 사유를 남겨 주세요."
        />
      </label>
      <label className="decision-check">
        <input
          type="checkbox"
          checked={checked}
          onChange={(event) => setChecked(event.target.checked)}
        />
        {action === "PAY"
          ? "대상 고객과 승인 금액을 확인했습니다."
          : "근무·계약 및 처리 근거를 확인했습니다."}
      </label>
      <div className="dialog-actions">
        <button className="secondary" onClick={close}>
          취소
        </button>
        <button
          className="primary"
          disabled={!checked || !reason.trim()}
          onClick={() => confirm(reason)}
        >
          {title} 확정
        </button>
      </div>
    </dialog>
  );
}
