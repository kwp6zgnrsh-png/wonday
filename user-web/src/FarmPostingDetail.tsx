import { useState } from "react";
import { FarmJobOverview } from "./FarmDiscovery";
import FarmWorkplaceMap from "./FarmWorkplaceMap";
import { WorkplaceWeather } from "./TodayWeather";
import { isFarmJobSessionError } from "./farmJobApi";
import { breakTime, detailCard, recruitmentName, timeRange, unavailableMessage, workGroupName } from "./farmJobPresentation";
import { useFarmPostingDetail } from "./useFarmJobQuery";

export default function FarmPostingDetail({ memberId, postingId, onCheckSession, favorite = false, onFavoriteChange }: {
  memberId: number; postingId: number; onCheckSession: () => void;
  favorite?: boolean; onFavoriteChange?: () => void;
}) {
  const query = useFarmPostingDetail(memberId, postingId);
  const [selected, setSelected] = useState<string[]>([]);
  if (query.loading) return <article className="farm-job-detail"><p className="farm-query-notice" role="status">공고 상세를 불러오고 있어요.</p></article>;
  if (query.error) return <article className="farm-job-detail"><div className="farm-auth-error" role="alert">
    <p>{query.error.message}</p>
    <button type="button" className="secondary" onClick={isFarmJobSessionError(query.error) ? onCheckSession : query.retry}>
      {isFarmJobSessionError(query.error) ? "로그인 상태 다시 확인" : "공고 다시 조회"}
    </button>
  </div></article>;
  if (!query.data) return null;
  const posting = query.data;
  const openDates = posting.schedules.filter(row => row.status === "OPEN" &&
    !["SCHEDULE_STARTED", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_START_TIME_UNAVAILABLE"].includes(row.unavailableReason ?? ""));
  const selectedCount = posting.schedules.filter(row => row.canApply && selected.includes(row.workScheduleId + ":" + row.termsVersion)).length;
  return <article className="farm-job-detail">
    <FarmJobOverview job={detailCard(posting)} openDays={openDates.length} favorite={favorite} onFavoriteChange={onFavoriteChange} />
    <p className="farm-query-notice">작업군 · {workGroupName(posting.workGroupId)}</p>
    <section className="farm-detail-dates" aria-labelledby="farm-server-dates">
      <h3 id="farm-server-dates">근무일과 지원 가능 여부</h3>
      <p className="farm-query-caption">시간대: {posting.timeZone} · 날짜별 근무시간을 확인해 주세요.</p>
      <button type="button" className="secondary" onClick={query.retry}>최신 일정 다시 조회</button>
      {!posting.schedules.length && <p className="farm-empty">등록된 근무일이 없어요.</p>}
      {posting.schedules.map(row => {
        const key = row.workScheduleId + ":" + row.termsVersion;
        return <button type="button" className="date-row farm-apply-date farm-server-date" key={row.workScheduleId}
          disabled={!row.canApply} aria-pressed={row.canApply && selected.includes(key)}
          onClick={() => setSelected(previous => previous.includes(key) ? previous.filter(item => item !== key) : [...previous, key])}>
          <span className="farm-apply-date-mark" aria-hidden="true">{row.canApply ? "✓" : "−"}</span>
          <span>
            <strong>{row.workDate} · {recruitmentName(row.status)}</strong>
            <small>근무 {timeRange(row.plannedStartAt, row.plannedEndAt, row.workDate)} · {breakTime(row)}</small>
            <small>확정 {row.confirmedCount}명 · 남은 자리 {row.remainingSlots}명</small>
            <small>{row.canApply ? "지원 가능한 날짜" : unavailableMessage(row.unavailableReason)}</small>
          </span>
        </button>;
      })}
      <p className="farm-query-caption" role="status">{selectedCount ? selectedCount + "개 날짜 선택 · " : ""}현재는 근무일 조회와 선택만 가능해요. 온라인 지원은 준비 중이에요.</p>
    </section>
    <FarmWorkplaceMap address={posting.workLocation} registeredPin={posting.latitude !== null && posting.longitude !== null
      ? { latitude: posting.latitude, longitude: posting.longitude } : undefined} />
    <WorkplaceWeather address={posting.workLocation} />
  </article>;
}
