import { useContext, useEffect, useRef, useState } from "react";
import { FarmJobOverview } from "./FarmDiscovery";
import FarmWorkplaceMap from "./FarmWorkplaceMap";
import { WorkplaceWeather } from "../../weather/TodayWeather";
import FarmIcon from "./FarmIcon";
import { isFarmJobSessionError } from "../api/farmJobApi";
import type { FarmPostingSchedule } from "../api/farmJobApi";
import type { FarmApplyResult } from "../api/farmApplyApi";
import { breakTime, detailCard, recruitmentName, timeRange, unavailableMessage } from "../model/farmJobPresentation";
import { useFarmPostingDetail } from "../hooks/useFarmJobQuery";
import { useFarmApplication } from "../hooks/useFarmApplication";
import { FarmFavoriteContext } from "../model/farmFavoriteContext";

const receiptTime = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short",
});

export default function FarmPostingDetail({ memberId, postingId, onCheckSession, onApplied, favorite = false, onFavoriteChange }: {
  memberId: number; postingId: number; onCheckSession: () => void;
  onApplied?: (result: FarmApplyResult) => void;
  favorite?: boolean; onFavoriteChange?: () => void;
}) {
  const query = useFarmPostingDetail(memberId, postingId);
  const application = useFarmApplication(memberId, postingId);
  const favoriteSession=useContext(FarmFavoriteContext);
  const returnRefreshPending=useRef(false);
  useEffect(()=>{if(!query.loading)returnRefreshPending.current=false;},[query.loading]);
  const [away,setAway]=useState(document.visibilityState==="hidden");
  const [selected, setSelected] = useState<string[]>([]);
  const posting = query.data;
  const keyOf = (row: FarmPostingSchedule) => [memberId, postingId, row.workScheduleId, row.termsVersion].join(":");
  const pending = application.phase === "submitting";
  const querySessionError = query.error !== null && isFarmJobSessionError(query.error);
  const sessionError = querySessionError || application.sessionBlocked;
  const interactionReady=!away&&!query.loading&&(!favoriteSession||favoriteSession.ready);
  const personalStateReady = interactionReady && !sessionError;
  const selectedSchedules = personalStateReady ? posting?.schedules.filter(row => row.canApply && selected.includes(keyOf(row))) ?? [] : [];
  const selectedCount = selectedSchedules.length;
  const blocked = !interactionReady || pending || application.phase === "uncertain" || application.phase === "rejected" || sessionError;
  const openDates = posting?.schedules.filter(row => row.status === "OPEN" &&
    !["SCHEDULE_STARTED", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_START_TIME_UNAVAILABLE"].includes(row.unavailableReason ?? "")) ?? [];

  function receive(result: FarmApplyResult | null) {
    if (!result) return;
    setSelected([]);
    // 접수 응답을 먼저 보존한다. 이후 조회 실패를 접수 실패로 바꾸지 않는다.
    query.retry();
    onApplied?.(result);
  }
  async function submit() {
    if (blocked || !posting || selectedCount < 1 || selectedCount > 100) return;
    receive(await application.submit(selectedSchedules.map(row => ({
      workScheduleId: row.workScheduleId, termsVersion: row.termsVersion,
    }))));
  }
  async function confirmReceipt() { if(!interactionReady)return;receive(await application.retry()); }
  // 읽기 복구는 지원 제출·결과 재확인과 분리한다. 찜 인증 실패도 이 버튼에서 복구한다.
  function retryDetail() {
    if (away || query.loading || pending || application.phase === "uncertain" || sessionError) return;
    if (favoriteSession && !favoriteSession.ready) favoriteSession.recheckSession();
    query.retry();
  }
  function review() {
    if (!interactionReady || pending || application.phase === "uncertain" || sessionError) return;
    setSelected([]);
    application.reset();
    query.retry();
  }
  useEffect(() => {
    const hide=()=>setAway(true);
    function refreshOnReturn() {
      if(document.visibilityState==="hidden"){hide();return;}
      setAway(false);
      if (query.loading || !posting || pending || application.phase === "uncertain" || sessionError || returnRefreshPending.current) return;
      // 연속 복귀 이벤트가 같은 상세 조회를 중복 시작하지 않게 한다.
      returnRefreshPending.current=true;
      query.retry();
    }
    window.addEventListener("blur",hide);window.addEventListener("pagehide",hide);
    window.addEventListener("focus", refreshOnReturn);window.addEventListener("pageshow",refreshOnReturn);
    document.addEventListener("visibilitychange", refreshOnReturn);
    return () => {
      window.removeEventListener("blur",hide);window.removeEventListener("pagehide",hide);
      window.removeEventListener("focus", refreshOnReturn);window.removeEventListener("pageshow",refreshOnReturn);
      document.removeEventListener("visibilitychange", refreshOnReturn);
    };
  });
  function toggle(row: FarmPostingSchedule) {
    if (blocked) return;
    if (application.phase === "success") application.reset();
    const key = keyOf(row);
    setSelected(previous => {
      if (previous.includes(key)) return previous.filter(item => item !== key);
      const count = posting?.schedules.filter(item => item.canApply && previous.includes(keyOf(item))).length ?? 0;
      return count >= 100 ? previous : [...previous, key];
    });
  }

  return <article className="farm-job-detail">
    {away&&<p role="status">창으로 돌아오면 지원 조작을 다시 사용할 수 있어요.</p>}
    {query.loading && <p className="farm-query-notice" role="status">공고 상세를 불러오고 있어요.</p>}
    {query.error && <div className="farm-auth-error" role="alert">
      <p>{query.error.message}</p>
      <button type="button" className="secondary" disabled={away || query.loading || pending || (!sessionError && application.phase === "uncertain")}
        onClick={sessionError ? onCheckSession : retryDetail}>
        {sessionError ? "로그인 상태 다시 확인" : "공고 다시 조회"}
      </button>
    </div>}
    {posting && <>
      <FarmJobOverview job={detailCard(posting)} openDays={openDates.length} favorite={favorite} onFavoriteChange={onFavoriteChange} showTask={false} />
      <section className="farm-detail-dates farm-posting-apply-panel" aria-labelledby="farm-server-dates">
        <h3 id="farm-server-dates">근무일과 지원 가능 여부</h3>
        {!posting.schedules.length && <p className="farm-empty">등록된 근무일이 없어요.</p>}
        {posting.schedules.map(row => {
          const key = keyOf(row);
          return <button type="button" className="date-row farm-apply-date farm-server-date" key={row.workScheduleId}
            disabled={!row.canApply || blocked} aria-pressed={personalStateReady && row.canApply && selected.includes(key)}
            onClick={() => toggle(row)}>
            <span className="farm-apply-date-mark" aria-hidden="true">{personalStateReady && row.canApply ? "✓" : "−"}</span>
            <span>
              <strong>{row.workDate} · {recruitmentName(row.status)}</strong>
              <small>근무 {timeRange(row.plannedStartAt, row.plannedEndAt, row.workDate)} · {breakTime(row)}</small>
              <small>확정 {row.confirmedCount}명 · 남은 자리 {row.remainingSlots}명</small>
              <small>{personalStateReady ? row.canApply ? "지원 가능한 날짜" : unavailableMessage(row.unavailableReason) : "확인 완료 후 지원 가능 여부를 표시해요."}</small>
            </span>
          </button>;
        })}
        <p className="farm-query-caption" role="status" hidden={!selectedCount}>
          {selectedCount ? selectedCount + "개 날짜 선택" : ""}
        </p>
        <div className="farm-apply-footer farm-server-apply">
          <button type="button" className="primary" onClick={() => { void submit(); }}
            disabled={blocked || selectedCount < 1 || selectedCount > 100}>
            {!personalStateReady ? "확인 완료 후 지원할 수 있어요" : pending ? "지원 접수 확인 중…" : selectedCount ? selectedCount + "개 날짜에 지원하기" : "지원할 날짜를 선택해 주세요"}
            <FarmIcon name="arrow" />
          </button>
        </div>
      </section>
    </>}
    {interactionReady && application.phase !== "idle" && <section className="farm-server-application" aria-label="지원 접수 결과" aria-busy={pending}>
      {pending && <p className="farm-query-notice" role="status">접수를 확인하고 있어요. 같은 버튼을 다시 누르지 않아도 돼요.</p>}
      {application.error && <div className="farm-auth-error" role="alert">
        <p>{application.result ? "앞서 확인한 지원 접수는 유지돼요. " : ""}{application.error.message}</p>
        {sessionError && <button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 다시 확인</button>}
        {application.phase === "rejected" && !sessionError && <button type="button" className="secondary" onClick={review}>
          {application.error.status === 409 ? "최신 조건 확인하고 다시 선택" : "최신 일정 확인하고 다시 선택"}
        </button>}
      </div>}
      {(application.phase === "uncertain" || application.sessionBlocked) && <div className="farm-query-notice">
        <p>{application.sessionBlocked
          ? "로그인 상태를 확인하기 전까지 이전 접수 결과를 숨겼어요. 같은 계정으로 돌아온 뒤 같은 요청으로 접수를 확인해 주세요."
          : "처음 선택한 날짜와 조건을 유지해 접수 결과를 확인해요. 결과가 확인될 때까지 날짜 변경과 새 지원을 잠시 막았어요. 이 화면을 유지한 채 접수 결과를 확인해 주세요."}</p>
        <button type="button" className="primary" disabled={pending} onClick={() => { void confirmReceipt(); }}>같은 요청으로 접수 확인</button>
      </div>}
      {application.result && !sessionError && <div className="farm-application-receipt" role="status">
        <h3>{application.result.status === 201 ? "지원 접수 완료" : "기존 접수 결과 확인"}</h3>
        <p>{application.result.applications.length}개 날짜의 지원을 접수했어요. 처음 접수할 때 지원 대기로 기록됐어요.</p>
        <ul>
          {application.result.applications.map(row => <li key={row.applicationId}>
            <strong>지원 번호 {row.applicationId} · {row.applicationRound}회차</strong>
            <span>{posting?.schedules.find(schedule => schedule.workScheduleId === row.workScheduleId)?.workDate ?? "일정 번호 " + row.workScheduleId} · 접수 당시 지원 대기</span>
            <small>접수 시각 {receiptTime.format(new Date(row.appliedAt))} (한국 시간)</small>
          </li>)}
        </ul>
        <p className="farm-query-caption">이 내용은 최초 접수 결과예요. 이후 선정·취소 상태는 지원 내역에서 확인해야 해요. 지원 내역 화면의 서버 연결은 준비 중이에요.</p>
        <button type="button" className="secondary" disabled={pending} onClick={() => { void confirmReceipt(); }}>접수 결과 다시 확인</button>
      </div>}
    </section>}
    {posting && <>
      <FarmWorkplaceMap address={posting.workLocation} registeredPin={posting.latitude !== null && posting.longitude !== null
        ? { latitude: posting.latitude, longitude: posting.longitude } : undefined} />
      <WorkplaceWeather address={posting.workLocation} />
    </>}
  </article>;
}
