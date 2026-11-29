import Icon from "../components/Icon";
import { Badge, SectionHead } from "../components/ui";
import { preparationLabels, reasonLabels } from "../demo/fixtures";
import { stations } from "../demo/stations";
import type { Claim, CollectionJob, Page } from "../demo/types";
import { dateTime, stationName } from "../lib/presentation";

export default function Dashboard({
  claims,
  jobs,
  navigate,
}: {
  claims: Claim[];
  jobs: CollectionJob[];
  navigate: (page: Page, id?: number) => void;
}) {
  const attention = claims.filter((claim) => claim.preparation !== "READY");
  const failed = jobs.filter((job) => job.state === "FAILED");
  return (
    <>
      <section className="welcome-panel">
        <div>
          <span className="eyebrow">WONDAY OPERATIONS</span>
          <h2>
            농업인의 하루를 지키는 일,
            <br />
            <strong>확인할 업무부터 차근차근.</strong>
          </h2>
          <p>
            접수 근거와 자료 준비 상태를 확인하고
            <br className="desktop-break" /> 다음 심사를 준비하세요.
          </p>
          <button className="primary" onClick={() => navigate("claims")}>
            접수 현황 살펴보기 <Icon name="arrow" size={17} />
          </button>
        </div>
        <div className="hero-document" aria-hidden="true">
          <div className="document-top">
            <span className="brand-mark">W</span>
            <span>WON데이 보험</span>
            <i />
          </div>
          <div className="document-title">
            한 건의 접수에 담긴
            <br />
            하루를 살펴봅니다.
          </div>
          <div className="document-lines">
            <span />
            <span />
            <span />
          </div>
          <div className="document-check">
            <Icon name="check" size={22} />
          </div>
          <div className="floating-chip">
            <Icon name="folder" size={16} /> 근거부터 꼼꼼하게
          </div>
        </div>
      </section>
      <div className="metrics">
        {[
          {
            label: "예시 접수",
            value: claims.length,
            caption: "심사 중인 가상 접수",
            icon: "folder" as const,
            page: "claims" as const,
            tone: "blue",
          },
          {
            label: "자료 확인 필요",
            value: attention.length,
            caption: "좌표·기상 자료 확인",
            icon: "alert" as const,
            page: "claims" as const,
            tone: "amber",
          },
          {
            label: "기상 수집 실패",
            value: failed.length,
            caption: "시도 이력 확인 및 재시도",
            icon: "cloud" as const,
            page: "weather" as const,
            tone: "red",
          },
          {
            label: "고정 관측소",
            value: stations.length,
            caption: "경기 지역 · RDA",
            icon: "pin" as const,
            page: "stations" as const,
            tone: "green",
          },
        ].map((item) => (
          <button
            className="metric"
            key={item.label}
            onClick={() => navigate(item.page)}
          >
            <span className={`metric-icon icon-${item.tone}`}>
              <Icon name={item.icon} />
            </span>
            <span className="metric-label">
              {item.label}
              <Icon name="chevron" size={15} />
            </span>
            <strong>
              {item.value}
              <small>{item.page === "stations" ? "개" : "건"}</small>
            </strong>
            <span className="metric-caption">{item.caption}</span>
          </button>
        ))}
      </div>
      <div className="dashboard-columns">
        <section className="panel">
          <SectionHead
            title="최근 접수"
            description="접수 당시의 근거를 확인해 주세요."
            action={
              <button
                className="text-button"
                onClick={() => navigate("claims")}
              >
                전체 보기 <Icon name="arrow" size={15} />
              </button>
            }
          />
          <div className="recent-list">
            {claims.slice(0, 4).map((claim) => (
              <button
                className="recent-item"
                onClick={() => navigate("claims", claim.id)}
                key={claim.id}
              >
                <span className="avatar">{claim.memberName.slice(0, 1)}</span>
                <span className="recent-copy">
                  <strong>
                    {claim.memberName} <small>접수 #{claim.id}</small>
                  </strong>
                  <span>
                    {claim.location.split(" · ")[0]} ·{" "}
                    {reasonLabels[claim.reason]}
                  </span>
                </span>
                <span className="recent-status">
                  <Badge tone={preparationLabels[claim.preparation].tone}>
                    {preparationLabels[claim.preparation].label}
                  </Badge>
                  <small>{dateTime(claim.openedAt)}</small>
                </span>
                <Icon name="chevron" size={16} />
              </button>
            ))}
          </div>
        </section>
        <section className="panel attention-panel">
          <SectionHead
            title="먼저 확인해 주세요"
            description="자료가 준비되어야 다음 단계로 이어집니다."
          />
          <div className="attention-list">
            {failed.map((job) => (
              <button
                className="attention-item"
                key={job.id}
                onClick={() => navigate("weather", job.id)}
              >
                <span className="attention-icon icon-red">
                  <Icon name="cloud" size={19} />
                </span>
                <span>
                  <strong>기상 원본 수집 실패</strong>
                  <small>
                    {stationName(job.stationCode)} · {job.date}
                  </small>
                  <span className="inline-link">
                    수집 이력 확인 <Icon name="arrow" size={13} />
                  </span>
                </span>
              </button>
            ))}
            {attention.slice(0, 2).map((claim) => (
              <button
                className="attention-item"
                key={claim.id}
                onClick={() => navigate("claims", claim.id)}
              >
                <span className="attention-icon icon-amber">
                  <Icon name={claim.stationCode ? "alert" : "pin"} size={19} />
                </span>
                <span>
                  <strong>{preparationLabels[claim.preparation].label}</strong>
                  <small>
                    접수 #{claim.id} · {claim.memberName}
                  </small>
                  <span className="inline-link">
                    접수 근거 확인 <Icon name="arrow" size={13} />
                  </span>
                </span>
              </button>
            ))}
          </div>
        </section>
      </div>
      <div className="roadmap-strip">
        <Icon name="info" />
        <div>
          <strong>심사에 필요한 정보부터 준비하고 있어요.</strong>
          <p>
            모델 분석 결과와 최종 승인·지급은 규격과 정책 확정 후 연결합니다.
          </p>
        </div>
        <Badge>연동 준비</Badge>
      </div>
    </>
  );
}
