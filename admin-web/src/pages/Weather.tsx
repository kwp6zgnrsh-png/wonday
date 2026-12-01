import { useEffect, useRef, useState } from "react";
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
import type { CollectionJob, JobState, Page } from "../demo/types";
import { dateTime, jobLabels, stationName } from "../lib/presentation";

function JobDetail({
  job,
  close,
  retry,
}: {
  job: CollectionJob;
  close: () => void;
  retry: () => void;
}) {
  const summary = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const frame = requestAnimationFrame(() => {
      summary.current?.scrollIntoView({ block: "center", behavior: "instant" });
    });
    return () => cancelAnimationFrame(frame);
  }, [job.id]);
  return (
    <aside
      className="panel detail-panel"
      aria-label={`수집 작업 ${job.id} 상세`}
    >
      <div ref={summary} className="weather-detail-summary">
        <DetailHeader
          eyebrow={`COLLECTION #${job.id}`}
          title={stationName(job.stationCode)}
          onClose={close}
        />
        <div className="detail-badges">
          <Badge tone={jobLabels[job.state].tone}>
            {jobLabels[job.state].label}
          </Badge>
          <span className="muted mono">{job.stationCode}</span>
        </div>
      </div>
      <div className="detail-content">
        <h3>수집 작업 정보</h3>
        <Facts
          items={[
            ["관측일", job.date],
            ["최근 갱신", dateTime(job.updatedAt)],
            ["시도 횟수", `${job.attempts.length}회`],
            [
              "원본 관측 건수",
              job.observationCount === null
                ? "미확보"
                : `${job.observationCount}건`,
            ],
          ]}
        />
        {job.errorCode && (
          <Notice tone="red">
            <strong>기상 API 연결 실패</strong>
            <p>
              외부 요청을 완료하지 못한 예시입니다. 이전 시도 내역을 확인한 후
              재시도할 수 있습니다.
            </p>
            <code>{job.errorCode}</code>
          </Notice>
        )}
        <div className="divider" />
        <h3>수집 시도 이력</h3>
        <ol className="timeline">
          {[...job.attempts].reverse().map((attempt) => (
            <li key={attempt.number}>
              <span
                className={`timeline-point ${attempt.state === "FAILED" ? "point-red" : ""}`}
              />
              <div>
                <strong>
                  {attempt.number}차 시도 ·{" "}
                  {attempt.trigger === "RETRY" ? "재시도" : "수동 수집"}
                </strong>
                <time>{dateTime(attempt.startedAt)}</time>
                <Badge tone={jobLabels[attempt.state].tone}>
                  {jobLabels[attempt.state].label}
                </Badge>
                {attempt.errorCode && <code>{attempt.errorCode}</code>}
              </div>
            </li>
          ))}
        </ol>
        <Notice tone="neutral">
          원본 수집 완료는 유효한 모델 입력 확보나 분석 완료를 뜻하지 않습니다.
          관측값 결측은 별도로 확인해야 합니다.
        </Notice>
        {job.state === "FAILED" ? (
          <button className="primary full-width" onClick={retry}>
            <Icon name="refresh" size={17} /> 재시도 흐름 미리보기
          </button>
        ) : (
          <p className="helper-text">
            {job.state === "RUNNING"
              ? "수집 중인 작업에 중복 실행을 요청하지 않습니다."
              : "원본 수집이 완료된 작업입니다."}
          </p>
        )}
      </div>
      <div className="detail-footnote">
        <Icon name="info" size={15} /> 실제 외부 기상 API 요청은 발생하지
        않습니다.
      </div>
    </aside>
  );
}

export default function Weather({
  jobs,
  selected,
  navigate,
  retry,
}: {
  jobs: CollectionJob[];
  selected: number | null;
  navigate: (page: Page, id?: number) => void;
  retry: (job: CollectionJob) => void;
}) {
  const [state, setState] = useState<"ALL" | JobState>("ALL");
  const [query, setQuery] = useState(() => new URLSearchParams(window.location.search).get("weatherStation") ?? "");
  const [date, setDate] = useState(() => { const value = new URLSearchParams(window.location.search).get("weatherDate") ?? ""; return /^\d{4}-\d{2}-\d{2}$/.test(value) ? value : ""; });
  const filtered = jobs.filter(
    (job) =>
      (state === "ALL" || job.state === state) &&
      `${job.stationCode} ${stationName(job.stationCode)}`.includes(
        query.trim(),
      ) &&
      (!date || job.date === date),
  );
  const current = jobs.find((job) => job.id === selected);
  return (
    <>
      <div className="mini-metrics">
        {(["FAILED", "RUNNING", "SUCCEEDED"] as const).map((value) => (
          <button
            key={value}
            className={state === value ? "active" : ""}
            onClick={() => setState(state === value ? "ALL" : value)}
          >
            <span className={`status-icon icon-${jobLabels[value].tone}`}>
              <Icon
                name={
                  value === "FAILED"
                    ? "alert"
                    : value === "RUNNING"
                      ? "clock"
                      : "check"
                }
                size={18}
              />
            </span>
            <span>{jobLabels[value].label}</span>
            <strong>
              {jobs.filter((job) => job.state === value).length}
              <small>건</small>
            </strong>
          </button>
        ))}
      </div>
      <Notice tone="neutral">
        날짜를 지정해 수집하는 작업의 시안입니다. 기상 자동 배치 시각과 분석
        구간은 아직 확정하지 않았습니다.
      </Notice>
      <div className={`split-layout weather-layout ${selected ? "with-detail" : ""}`}>
        {selected &&
          (current ? (
            <JobDetail
              key={current.id}
              job={current}
              close={() => navigate("weather")}
              retry={() => retry(current)}
            />
          ) : (
            <section className="panel">
              <Empty
                title="수집 작업을 찾을 수 없어요"
                description="시안에 없는 작업 ID입니다."
                action={
                  <button
                    className="secondary"
                    onClick={() => navigate("weather")}
                  >
                    목록으로
                  </button>
                }
              />
            </section>
          ))}
        <section className="panel list-panel">
          <SectionHead
            title="원본 수집 작업"
            description="관측소·관측일별 수집 상태와 이력"
          />
          <div className="table-toolbar">
            <Search
              value={query}
              onChange={setQuery}
              label="수집 관측소 검색"
              placeholder="관측소 이름 또는 코드 검색"
            />
            <label className="date-filter">
              <span className="sr-only">관측일 필터</span>
              <input
                type="date"
                value={date}
                onChange={(event) => setDate(event.target.value)}
              />
            </label>
            <label className="select-field">
              <span className="sr-only">수집 상태 필터</span>
              <select
                value={state}
                onChange={(event) =>
                  setState(event.target.value as "ALL" | JobState)
                }
              >
                <option value="ALL">전체 수집 상태</option>
                {Object.entries(jobLabels).map(([value, item]) => (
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
                  <th>관측소</th>
                  <th>관측일</th>
                  <th>수집 상태</th>
                  <th>시도</th>
                  <th>최근 갱신</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((job) => (
                  <tr
                    key={job.id}
                    className={selected === job.id ? "selected-row" : ""}
                  >
                    <td>
                      <button
                        className="table-link"
                        onClick={() => navigate("weather", job.id)}
                      >
                        <strong>
                          {stationName(job.stationCode)}{" "}
                          <Icon name="chevron" size={13} />
                        </strong>
                        <small className="mono">{job.stationCode}</small>
                      </button>
                    </td>
                    <td>{job.date}</td>
                    <td>
                      <Badge tone={jobLabels[job.state].tone}>
                        {jobLabels[job.state].label}
                      </Badge>
                    </td>
                    <td>{job.attempts.length}회</td>
                    <td className="date-cell">{dateTime(job.updatedAt)}</td>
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
                    setState("ALL");
                    setDate("");
                  }}
                >
                  필터 초기화
                </button>
              }
            />
          )}
          <div className="table-footer">
            <span>예시 검색 결과 {filtered.length}건</span>
            <span>원본 XML 수집</span>
          </div>
        </section>

      </div>
    </>
  );
}
