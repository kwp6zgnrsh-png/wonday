import { useState } from "react";
import Icon from "../components/Icon";
import {
  Badge,
  Notice,
  Empty,
  Search,
  SectionHead,
  DetailHeader,
  Facts,
} from "../components/ui";
import { demoClaims, preparationLabels, reasonLabels } from "../demo/fixtures";
import type { Claim, Page, Preparation } from "../demo/types";
import {
  dateTime,
  money,
  stationFor,
  timeFormatter,
} from "../lib/presentation";

function ClaimDetail({
  claim,
  close,
  openWeather,
}: {
  claim: Claim;
  close: () => void;
  openWeather: () => void;
}) {
  const [tab, setTab] = useState("overview");
  const station = stationFor(claim.stationCode);
  const preparation = preparationLabels[claim.preparation];
  return (
    <aside className="panel detail-panel" aria-label={`접수 ${claim.id} 상세`}>
      <DetailHeader
        eyebrow={`CLAIM #${claim.id}`}
        title={`${claim.memberName}님의 접수`}
        onClose={close}
      />
      <div className="detail-badges">
        <Badge tone="blue">심사 중</Badge>
        <Badge tone={preparation.tone}>{preparation.label}</Badge>
      </div>
      <nav className="detail-tabs" aria-label="접수 상세 항목">
        {[
          ["overview", "접수 근거"],
          ["work", "근무·계약"],
          ["history", "처리 이력"],
        ].map(([value, label]) => (
          <button
            key={value}
            aria-current={tab === value ? "page" : undefined}
            className={tab === value ? "active" : ""}
            onClick={() => setTab(value)}
          >
            {label}
          </button>
        ))}
      </nav>
      <div className="detail-content">
        {tab === "overview" && (
          <>
            <h3>취소 근거</h3>
            <Facts
              items={[
                [
                  "취소 사유",
                  `${reasonLabels[claim.reason]} · ${claim.reason}`,
                ],
                ["상세 사유", claim.reasonDetail],
                ["취소 시각", dateTime(claim.cancelledAt)],
                ["접수 시각", dateTime(claim.openedAt)],
                ["접수 경로", "근무 변경 기록 · 자동 접수"],
              ]}
            />
            <div className="divider" />
            <h3>선정된 관측소</h3>
            {station ? (
              <>
                <div className="station-summary">
                  <span className="station-pin">
                    <Icon name="pin" size={23} />
                  </span>
                  <div>
                    <strong>{station.name}</strong>
                    <small className="mono">{station.code}</small>
                  </div>
                  <Badge tone="green">선정됨</Badge>
                </div>
                <Facts
                  items={[
                    [
                      "근무지와 거리",
                      claim.distanceMeters === null
                        ? "미확보"
                        : `${(claim.distanceMeters / 1000).toFixed(2)} km · 예시`,
                    ],
                    ["관측소 주소", station.address],
                    ["선정 기준", "근무지 좌표와의 직선거리"],
                    [
                      "좌표",
                      `${station.latitude.toFixed(6)}, ${station.longitude.toFixed(6)}`,
                    ],
                  ]}
                />
              </>
            ) : (
              <Notice tone="amber">
                근무 약정에 좌표가 없어 미선정 상태입니다. 현재 공고의 좌표로
                임의 보완하지 않습니다.
              </Notice>
            )}
            <div className="divider" />
            <h3>자료 준비 상태</h3>
            <Notice tone={preparation.tone}>{preparation.description}</Notice>
            <button className="secondary full-width" onClick={openWeather}>
              기상 수집 관리 열기 <Icon name="arrow" size={15} />
            </button>
            <div className="divider" />
            <h3>모델 분석 및 지급</h3>
            <div className="pending-grid">
              <div>
                <span>R1 · 강수·강풍</span>
                <strong>분석 전</strong>
              </div>
              <div>
                <span>R2 · 온열</span>
                <strong>분석 전</strong>
              </div>
              <div className="pending-wide">
                <span>보상금</span>
                <strong>산정 전</strong>
              </div>
            </div>
            <p className="helper-text">
              분석이 완료되면 위험지수를 표시합니다. 보상금은 별도의 산정·승인
              절차를 거칩니다.
            </p>
          </>
        )}
        {tab === "work" && (
          <>
            <h3>확정 당시 근무 약정</h3>
            <Facts
              items={[
                ["근무 ID", `#${claim.assignmentId}`],
                ["근무일", claim.workDate],
                [
                  "근무 시간",
                  `${timeFormatter.format(new Date(claim.startAt))} – ${timeFormatter.format(new Date(claim.endAt))}`,
                ],
                ["작업지", claim.location],
                ["작물 / 작업", `${claim.crop} / ${claim.workType}`],
                ["약정 일당", money(claim.dailyWage)],
                [
                  "근무지 좌표",
                  claim.latitude === null
                    ? "미확보"
                    : `${claim.latitude.toFixed(6)}, ${claim.longitude?.toFixed(6)}`,
                ],
                ["시간 기준", "GMT+9"],
              ]}
            />
            <Notice>
              접수 당시 저장된 약정을 확인하는 영역입니다. 약정 일당은 보험금과
              다릅니다.
            </Notice>
            <div className="divider" />
            <h3>계약 요약</h3>
            <Facts
              items={[
                ["계약 ID", `#${claim.contractId}`],
                ["보험 회원 ID", `#${claim.memberId}`],
                ["상품명", claim.productName],
                ["약정 버전", "v1 · 예시"],
              ]}
            />
            <p className="helper-text">
              전체 계약 관리 메뉴 대신 해당 접수의 계약 근거를 함께 제공합니다.
            </p>
          </>
        )}
        {tab === "history" && (
          <>
            <h3>처리 이력</h3>
            <ol className="timeline">
              <li>
                <span className="timeline-point" />
                <div>
                  <strong>자동 접수</strong>
                  <time>{dateTime(claim.openedAt)}</time>
                  <p>근무 변경 기록에 따라 접수되었습니다.</p>
                  <Badge tone="blue">심사 중</Badge>
                </div>
              </li>
            </ol>
            <Notice>
              시연용 자동 접수 이력입니다. 모델 분석·승인·지급 이력은 생성하지
              않습니다.
            </Notice>
          </>
        )}
      </div>
      <div className="detail-footnote">
        <Icon name="info" size={15} /> 예시 접수 · 실제 심사 및 지급 기능 없음
      </div>
    </aside>
  );
}

export default function Claims({
  selected,
  navigate,
}: {
  selected: number | null;
  navigate: (page: Page, id?: number) => void;
}) {
  const [query, setQuery] = useState("");
  const [preparation, setPreparation] = useState<"ALL" | Preparation>("ALL");
  const [limit, setLimit] = useState(4);
  const filtered = demoClaims.filter(
    (claim) =>
      `${claim.id} ${claim.memberId} ${claim.memberName}`.includes(
        query.trim(),
      ) &&
      (preparation === "ALL" || claim.preparation === preparation),
  );
  const current = demoClaims.find((claim) => claim.id === selected);
  return (
    <>
      <Notice>
        접수 상태는 ‘심사 중’입니다. 아래 자료 준비 표시는 업무 확인용 시안이며,
        최종 심사 결과가 아닙니다.
      </Notice>
      <div className={`split-layout ${selected ? "with-detail" : ""}`}>
        <section className="panel list-panel">
          <SectionHead
            title="보상 접수 목록"
            description={`예시 데이터 ${demoClaims.length}건 · 최신 접수순`}
            action={<Badge tone="blue">심사 중</Badge>}
          />
          <div className="table-toolbar">
            <Search
              value={query}
              onChange={(value) => {
                setQuery(value);
                setLimit(4);
              }}
              label="접수 검색"
              placeholder="접수 ID, 회원 ID, 이름 검색"
            />
            <label className="select-field">
              <span className="sr-only">자료 준비 필터</span>
              <select
                value={preparation}
                onChange={(event) => {
                  setPreparation(event.target.value as "ALL" | Preparation);
                  setLimit(4);
                }}
              >
                <option value="ALL">모든 자료 준비 상태</option>
                {Object.entries(preparationLabels).map(([value, item]) => (
                  <option key={value} value={value}>
                    {item.label}
                  </option>
                ))}
              </select>
            </label>
          </div>
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>접수 / 근로자</th>
                  <th>근무 약정</th>
                  <th>취소 사유</th>
                  <th>자료 준비</th>
                  <th>접수 시각</th>
                </tr>
              </thead>
              <tbody>
                {filtered.slice(0, limit).map((claim) => (
                  <tr
                    key={claim.id}
                    className={selected === claim.id ? "selected-row" : ""}
                  >
                    <td>
                      <button
                        className="table-link"
                        onClick={() => navigate("claims", claim.id)}
                      >
                        <strong>
                          #{claim.id} <Icon name="chevron" size={13} />
                        </strong>
                        <span>
                          {claim.memberName}{" "}
                          <small>회원 #{claim.memberId}</small>
                        </span>
                      </button>
                    </td>
                    <td>
                      <strong>{claim.workDate}</strong>
                      <small>
                        {claim.crop} · {claim.workType}
                      </small>
                    </td>
                    <td>
                      <span
                        className={`reason reason-${claim.reason.toLowerCase()}`}
                      >
                        {reasonLabels[claim.reason]}
                      </span>
                    </td>
                    <td>
                      <Badge tone={preparationLabels[claim.preparation].tone}>
                        {preparationLabels[claim.preparation].label}
                      </Badge>
                    </td>
                    <td className="date-cell">{dateTime(claim.openedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {filtered.length === 0 && (
            <Empty
              action={
                <button
                  className="secondary"
                  onClick={() => {
                    setQuery("");
                    setPreparation("ALL");
                  }}
                >
                  필터 초기화
                </button>
              }
            />
          )}
          <div className="table-footer">
            <span>
              예시 검색 결과 {filtered.length}건 중{" "}
              {Math.min(limit, filtered.length)}건 표시
            </span>
            {filtered.length > limit && (
              <button
                className="secondary small"
                onClick={() => setLimit((value) => value + 4)}
              >
                더 보기 <Icon name="chevron" size={14} />
              </button>
            )}
          </div>
          <p className="panel-note">
            이름 검색·자료 준비 필터는 시안 기능입니다. API 연동 시 서버 조회
            조건에 맞춥니다.
          </p>
        </section>
        {selected &&
          (current ? (
            <ClaimDetail
              key={current.id}
              claim={current}
              close={() => navigate("claims")}
              openWeather={() => navigate("weather")}
            />
          ) : (
            <section className="panel">
              <Empty
                title="접수를 찾을 수 없어요"
                description="시안에 없는 접수 ID입니다."
                action={
                  <button
                    className="secondary"
                    onClick={() => navigate("claims")}
                  >
                    목록으로
                  </button>
                }
              />
            </section>
          ))}
      </div>
    </>
  );
}
