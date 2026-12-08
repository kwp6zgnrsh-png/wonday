import FarmSalaryAccountCard from "./FarmSalaryAccountCard";
import type { FarmSalaryAccount } from "../model/farmSalaryAccount";
import FarmFavoriteButton from "./FarmFavoriteButton";
import { useEffect, useLayoutEffect, useRef, useState } from "react";
import FarmCursorList from "./FarmCursorList";
import type { ReactNode } from "react";
import FarmIcon from "./FarmIcon";
import type { FarmIconName } from "./FarmIcon";
import FarmCropIcon from "./FarmCropIcon";
import FarmHomeJobs from "./FarmHomeJobs";
import FarmLocationDisclosure from "./FarmLocationDisclosure";
import FarmRegionMap from "./FarmRegionMap";
import { FarmSearchEditor } from "./FarmSearchControls";
import { browseModes, getFarmJobSearchFields, hasFarmFilters, searchFarmJobs } from "../model/farmSearch";
import type { FarmBrowseMode, FarmFilters, FarmSearchFilters } from "../model/farmSearch";
import type { WorkplacePin } from "../model/farmMapLocation";

export type FarmJob = {
  serverPosting?: true;
  matchingDates?: boolean;
  serverEmployerPosting?: true;
  recentlyViewed?: boolean;
  applicantCount?: number;
  pendingCount?: number;
  scheduleSummary?: string;
  recruitmentLabel?: string;
  workGroupId?: string | null;
  employerId?: string;
  id: number;
  title: string;
  crop: string;
  cropGroup?: string;
  type: string;
  place: string;
  workplacePin?: WorkplacePin;
  wage: number;
  count: number;
  dates: string[];
  start: string;
  end: string;
  rest: string;
  description: string;
  experience?: string;
  benefits?: string;
  extraDemoDatesAdded?: true;
  demoPosting?: true;
};

const won = new Intl.NumberFormat("ko-KR");
const workDay = new Intl.DateTimeFormat("ko-KR", { month: "long", day: "numeric", timeZone: "Asia/Seoul" });

export function FarmJobCard({ job, openDays, onOpen, favorite = false, onFavoriteChange }: {
  job: FarmJob;
  openDays: number;
  favorite?: boolean;
  onFavoriteChange?: () => void;
  onOpen: () => void;
}) {
  const fields = getFarmJobSearchFields(job);
  return (
    <article className="farm-job-item">
    <button type="button" className={job.recentlyViewed?"farm-job-card farm-job-card-recent":"farm-job-card"} onClick={onOpen}>
      <FarmCropIcon crop={job.crop} />
      <span className="farm-job-copy">
        <span className="farm-job-type">{job.serverPosting ? job.crop + " · " + job.type : fields.group + " > " + fields.crop + " · " + fields.type}{job.demoPosting && " · 예시"}</span>
        <strong>{job.title}</strong>
        <span className="farm-job-place"><FarmIcon name="pin" />{job.place}</span>
        <span className="farm-job-schedule">{job.serverPosting ? "상세에서 확인" : job.start + "–" + job.end} · 하루 {job.count}명</span>
        {job.serverPosting && <span className="farm-job-dates">{job.matchingDates ? "검색 조건에 맞는 근무일: " : "모집 근무일: "}
          {job.dates.slice(0, 3).map(d => d.replaceAll("-", ".")).join(" · ")}{job.dates.length > 3 ? " 외 " + (job.dates.length - 3) + "일" : ""} · 전체 일정은 상세에서 확인</span>}
        <span className="farm-job-experience">경력 · {fields.experience || "조건 미기재"}</span>
        {job.recentlyViewed&&<span className="farm-recent-label">방금 본 공고</span>}
        {job.serverEmployerPosting && <span className="farm-job-experience">지원자 {job.applicantCount}명 · 지원 대기 {job.pendingCount}명</span>}
        <span className="farm-job-meta">
          <span>{job.recruitmentLabel ?? (openDays > 0 ? `${openDays}일 모집` : job.serverEmployerPosting ? "모집 중인 날짜 없음" : "모집 마감")}</span>
          <b>{won.format(job.wage)}원 <small>/ 일</small></b>
        </span>
      </span>
      <span className="farm-job-arrow"><FarmIcon name="arrow" /></span>
    </button>
    <div className="farm-job-list-actions">
      <FarmLocationDisclosure job={job} />
      {onFavoriteChange && <FarmFavoriteButton postingId={job.serverPosting ? job.id : undefined} title={job.title} selected={favorite ?? false} onClick={onFavoriteChange} />}
    </div>
    </article>
  );
}

function FarmShortcuts({ items }: { items: ReadonlyArray<readonly [string, FarmIconName, () => void]> }) {
  return (
    <div className="farm-shortcuts">
      {items.map(([label, icon, action]) => (
        <button key={label} onClick={action}><span><FarmIcon name={icon} /></span>{label}</button>
      ))}
    </div>
  );
}

function FarmCropBackground() {
  return (<div className="farm-worker-crop-pattern" aria-hidden="true">
          <FarmCropIcon crop="배추" />
          <FarmCropIcon crop="당근" />
          <FarmCropIcon crop="무" />
          <FarmCropIcon crop="딸기" />
          <FarmCropIcon crop="오이" />
          <FarmCropIcon crop="토마토" />
          <FarmCropIcon crop="상추" />
          <FarmCropIcon crop="대파" />
          <FarmCropIcon crop="사과" />
          <FarmCropIcon crop="시금치" />
        </div>);
}

export function FarmHome({ displayName, employer, jobs, preferences, availableDates, onSettings, onOpen, applicationCount, favoriteCount, onManage, onCreate, onBookmarks, favoriteIds = [], onToggleFavorite, serverMode = false, serverPending = false, employerSummary, onRefresh, refreshDisabled, serverJobsContent }: {
  serverJobsContent?: ReactNode;
  onRefresh?: () => void;
  refreshDisabled?: boolean;
  employerSummary?: import("../api/farmEmployerJobApi").EmployerSummary;
  serverMode?: boolean;
  serverPending?: boolean;
  employer: boolean;
  displayName?: string;
  jobs: FarmJob[];
  favoriteIds?: readonly number[];
  onToggleFavorite?: (job: FarmJob) => void;
  preferences: FarmFilters;
  availableDates: (job: FarmJob) => string[];
  onSettings: () => void;
  onOpen: (job: FarmJob) => void;
  applicationCount: number | string;
  favoriteCount: number | string;
  onManage: () => void;
  onCreate: () => void;
  onBookmarks: () => void;
}) {
  return (
    <div className="farm-home">
      <section className="farm-home-spotlight farm-worker-spotlight" aria-labelledby="farm-home-heading">
        <FarmCropBackground />
        <div className="farm-home-heading">
          <h2 id="farm-home-heading" tabIndex={-1}>{displayName || (employer ? "이온농장" : "김하루")}님, 반가워요.</h2>
          <span className="farm-location"><FarmIcon name="pin" />{serverMode ? "전체 지역" : "경기도"}</span>
        </div>
        <div className="farm-worker-intro">
          <div className="farm-worker-intro-copy">
            <strong>{employer ? "함께 일할 분을 찾아요" : "농작업 일자리를 찾아요"}</strong>
          </div>
        </div>
        <div className={employer ? "farm-home-actions farm-home-employer-actions" : "farm-home-actions"} role="group" aria-label={employer ? "공고 등록" : "내 일자리 현황"}>
          {employer ? <button type="button" className="farm-home-create" onClick={onCreate}><FarmIcon name="plus" />공고 등록</button> : <>
          <button type="button" className="farm-home-stat-card" onClick={onManage}>
            <span>지원 현황</span>
            <strong>{applicationCount}건</strong>
            <FarmIcon name="arrow" />
          </button>
          <button type="button" className="farm-home-stat-card" onClick={onBookmarks}>
            <span>찜한 일자리</span>
            <strong>{favoriteCount}건</strong>
            <FarmIcon name="arrow" />
          </button></>}
        </div>
        {employer && serverMode && <div className="farm-home-employer-stats" role="group" aria-label="내 공고 전체 집계">
          {([["등록 공고", employerSummary?.postingCount, "건"], ["모집 중", employerSummary?.recruitingPostingCount, "건"]] as const).map(([label, value, unit]) =>
            <button type="button" className="farm-home-stat-card" key={label} onClick={onManage}><span>{label}</span><strong>{value ?? "—"}{unit}</strong><FarmIcon name="arrow" /></button>)}
        </div>}
      </section>
      <div className="farm-home-content farm-worker-content">
        {serverJobsContent ?? <FarmHomeJobs serverMode={serverMode} serverPending={serverPending} onRefresh={onRefresh} refreshDisabled={refreshDisabled} employer={employer} jobs={jobs} preferences={preferences} availableDates={availableDates}
          onSettings={onSettings} onOpen={onOpen} favoriteIds={favoriteIds} onToggleFavorite={onToggleFavorite} />}
      </div>
    </div>
  );
}
export function FarmJobList({ onRefresh, refreshDisabled = false, employer, serverSearchContent, serverRegionContent, serverMatchedContent, serverSearchKey, regionContent, jobs, mode, onModeChange, filters, onFilterChange, searchFilters, onSearchFilterChange, preferences, onSettings, onOpen, openDays, availableDates, favoriteIds = [], onToggleFavorite, serverMode = false, serverPending = false }: {
  onRefresh?: () => void;
  refreshDisabled?: boolean;
  serverRegionContent?: ReactNode;
  serverMode?: boolean;
  serverPending?: boolean;
  employer: boolean;
  regionContent?: ReactNode;
  serverSearchContent?: ReactNode;
  serverMatchedContent?: ReactNode;
  serverSearchKey?: string;
  displayName?: string;
  jobs: FarmJob[];
  favoriteIds?: readonly number[];
  onToggleFavorite?: (job: FarmJob) => void;
  mode: FarmBrowseMode;
  onModeChange: (mode: FarmBrowseMode) => void;
  filters: FarmFilters;
  onFilterChange: (filters: FarmFilters) => void;
  searchFilters: FarmSearchFilters;
  onSearchFilterChange: (filters: FarmSearchFilters) => void;
  preferences: FarmFilters;
  onSettings: () => void;
  onOpen: (job: FarmJob) => void;
  openDays: (job: FarmJob) => number;
  availableDates: (job: FarmJob) => string[];
}) {
  const workerServerMode = serverMode && !employer;
  const [searchPanel, setSearchPanel] = useState(searchFilters.dates.length || searchFilters.startTime || searchFilters.endTime ? 3 : searchFilters.crop.length || searchFilters.group.length ? 1 : searchFilters.experience.length || searchFilters.type.length ? 2 : 0);
  if(workerServerMode&&mode==="맞춤 일자리")return <section className="farm-list" aria-labelledby="farm-list-title">
    <div className="farm-list-intro"><h2 id="farm-list-title">일자리 정보</h2></div>
    <div className="farm-segmented farm-browse-modes" role="group" aria-label="일자리 메뉴">{browseModes.map(value=><button type="button" key={value} aria-pressed={value===mode} onClick={()=>onModeChange(value)}>{value}</button>)}</div>
    {serverMatchedContent}
  </section>;
  const openJobs = jobs.filter((job) => openDays(job) > 0);
  const hasPreferences = hasFarmFilters(preferences);
  const results = workerServerMode ? jobs : mode === "맞춤 일자리"
    ? hasPreferences ? searchFarmJobs(openJobs, preferences) : []
    : mode === "일자리 상세검색" ? searchFarmJobs(jobs, searchFilters, availableDates) : searchFarmJobs(openJobs, filters);
  return (
    <section className="farm-list" aria-labelledby="farm-list-title">
      <div className="farm-list-intro">
        <h2 id="farm-list-title">{employer ? "내 공고 관리" : "일자리 정보"}</h2>
        {employer && onRefresh && <button type="button" className="farm-results-refresh" aria-label="내 공고 새로고침" title="내 공고 새로고침" disabled={refreshDisabled} onClick={onRefresh}><FarmIcon name="refresh" /></button>}
      </div>
      {!employer && <div className="farm-segmented farm-browse-modes" role="group" aria-label="일자리 메뉴">
        {browseModes.map((value) => (
          <button key={value} type="button" aria-pressed={value === mode} onClick={() => { if (value !== mode) onModeChange(value); }}>{value}</button>
        ))}
      </div>}
      {mode === "일자리 상세검색" && <fieldset className="farm-server-search-fields" disabled={workerServerMode && !serverSearchContent}>{workerServerMode && serverSearchContent ? serverSearchContent : <FarmSearchEditor showTime={!employer} applied={searchFilters} jobs={jobs} onApply={onSearchFilterChange} regionContent={employer ? regionContent : undefined} onPanelChange={setSearchPanel} />}</fieldset>}
      {workerServerMode && mode === "지역별 일자리" && serverRegionContent}
      {!workerServerMode && mode === "맞춤 일자리" && (
        <section className="farm-search-note" aria-label="맞춤 조건">
          <p>{hasPreferences ? Object.values(preferences).filter(Boolean).join(" · ") : "관심 조건을 저장하면 맞춤 공고를 볼 수 있어요."}</p>
          <button className="secondary" onClick={onSettings}>맞춤 설정</button>
        </section>
      )}
      {!workerServerMode && mode === "지역별 일자리" && (
        <section className="farm-search-note" aria-label="시·군별 모집 현황">
          <FarmRegionMap jobs={openJobs} selected={filters.region} onChoose={(region) => onFilterChange({ ...filters, region })} />
        </section>
      )}
      {!(employer && regionContent && searchPanel === 0 && mode === "일자리 상세검색") && <>
      <div className={workerServerMode ? "farm-list-toolbar farm-list-results-band" : "farm-list-toolbar"}>
        <p role="status">{serverMode ? "조회한 공고" : "공고"} <strong>{serverPending ? "—" : results.length}건</strong></p>
        {workerServerMode && onRefresh && <button type="button" className="farm-results-refresh" aria-label="공고 목록 새로고침" title="새로고침" disabled={serverPending} onClick={onRefresh}><FarmIcon name="refresh" /></button>}
      </div>
      {!serverPending && results.length === 0 && (mode !== "맞춤 일자리" || hasPreferences) && <p className="farm-empty">조건에 맞는 공고가 없어요.</p>}
      <FarmCursorList remote={workerServerMode} items={results} queryKey={JSON.stringify([mode, filters, searchFilters, preferences, serverSearchKey])}
        renderItem={(job) => <FarmJobCard key={job.id} job={job} openDays={openDays(job)} onOpen={() => onOpen(job)} favorite={favoriteIds.includes(job.id)}
          onFavoriteChange={onToggleFavorite ? () => onToggleFavorite(job) : undefined} />} />
      </>}
    </section>
  );
}

export function FarmProfile({ displayName, employer, metrics, children, activeMetric, onMetricSelect, onManage, onCreate, onResumeManagement, onInsurance, onLogout, salaryAccount, onSaveSalaryAccount, salaryAccountContent, onBankingOpen, onEditProfile, registerSalaryAccount = false, logoutPending = false }: {
  onEditProfile?: (page: "이력서·경력" | "맞춤 설정" | "급여 수령 계좌") => void;
  registerSalaryAccount?: boolean;
  employer: boolean;
  displayName?: string;
  metrics: ReadonlyArray<readonly [string, number | string, ("건" | "명" | "")?]>;
  children?: ReactNode;
  activeMetric?: string;
  onMetricSelect?: (index: number) => void;
  onManage: () => void;
  onCreate: () => void;
  onResumeManagement: () => void;
  onInsurance: () => void;
  onLogout: () => void;
  logoutPending?: boolean;
  salaryAccountContent?: ReactNode;
  onBankingOpen?: () => void;
  salaryAccount?: FarmSalaryAccount;
  onSaveSalaryAccount?: (value: FarmSalaryAccount | undefined) => void;
}) {
  const jobSection = useRef<HTMLDivElement>(null);
  const pendingListScroll = useRef(false);
  const stopListScroll = useRef<(() => void) | null>(null);
  useEffect(() => () => stopListScroll.current?.(), []);
  useLayoutEffect(() => {
    if (!pendingListScroll.current) return;
    pendingListScroll.current = false;
    stopListScroll.current?.();
    const content = jobSection.current;
    const screen = content?.closest<HTMLElement>(".farm-screen");
    if (!content || !screen) return;
    let frame = 0;
    let stopped = false;
    const move = () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => {
        if (!stopped && content.isConnected) screen.scrollTo({ top: screen.scrollHeight, behavior: "instant" });
      });
    };
    const interactionTarget = screen.closest<HTMLElement>(".phone") ?? screen;
    const observer = new ResizeObserver(move);
    observer.observe(content);
    const stop = () => {
      stopped = true;
      cancelAnimationFrame(frame);
      observer.disconnect();
      for (const event of ["wheel", "touchstart", "pointerdown", "keydown"]) interactionTarget.removeEventListener(event, stop);
    };
    for (const event of ["wheel", "touchstart", "pointerdown", "keydown"]) interactionTarget.addEventListener(event, stop, { passive: true });
    stopListScroll.current = stop;
    move();
  });
  const [profilePanel, setProfilePanel] = useState<string | null>(registerSalaryAccount ? "salary" : null);
  const context = JSON.stringify([activeMetric, registerSalaryAccount]);
  const [previousContext, setPreviousContext] = useState("");
  if (previousContext !== context) {
    setPreviousContext(context);
    if (registerSalaryAccount || activeMetric === "급여 수령 계좌") setProfilePanel("salary");
    else if (activeMetric === "이력서·경력") setProfilePanel("resume");
    else if (activeMetric === "맞춤 설정") setProfilePanel("preferences");
    else if (activeMetric === "찜한 일자리" || activeMetric === "맞춤 일자리") setProfilePanel("jobs");
    else setProfilePanel(null);
  }
  return (
    <div className="farm-profile" data-profile-panel={employer ? undefined : profilePanel ?? "none"}>
      <section className="farm-profile-hero" aria-labelledby="farm-profile-title">
        <FarmCropBackground />
        <button
          type="button"
          className="farm-profile-logout"
          disabled={logoutPending}
          onClick={onLogout}
        >
          <FarmIcon name="logout" />
          {logoutPending ? "로그아웃 중…" : "로그아웃"}
        </button>
        <div className="farm-profile-account">
          <span className="farm-profile-avatar" aria-hidden="true">{displayName?.slice(0, 1) || (employer ? "온" : "하")}</span>
          <div>
            <p>{employer ? "고용주" : "근로자"} 계정</p>
            <strong>{displayName || (employer ? "이온농장" : "김하루")}님</strong>
          </div>
        </div>
        <div className={employer ? "farm-profile-metrics farm-employer-profile-metrics" : "farm-profile-metrics"} role="group" aria-label="내 일자리 현황">
          {metrics.map(([label, count, unit], index) => (
            <button key={label} type="button" aria-pressed={onMetricSelect && (employer || index !== 0) ? activeMetric === label : undefined}
              aria-controls={!employer && index !== 0 ? "farm-profile-content" : undefined}
              onClick={() => {
                if (onMetricSelect) {
                  stopListScroll.current?.();
                  pendingListScroll.current = index !== 0;
                  setProfilePanel("jobs");
                  onMetricSelect(index);
                  // 이미 선택한 목록을 다시 누를 때도 같은 위치로 이동한다.
                  if (index !== 0 && activeMetric === metrics[index]?.[0]) {
                    requestAnimationFrame(() => {
                      const screen = jobSection.current?.closest<HTMLElement>(".farm-screen");
                      screen?.scrollTo({ top: screen.scrollHeight, behavior: "instant" });
                    });
                  }
                } else onManage();
              }}>
              <strong>{count}{unit ?? "건"}</strong><span>{label}</span>{employer && <FarmIcon name="arrow" />}
            </button>
          ))}
        </div>
      </section>
      {(!employer || onBankingOpen) && <nav className="farm-profile-menu-grid" aria-label="MY 메뉴">
        {(employer ? [["salary", "급여 출금 계좌", "계좌 등록·관리", "bank"]] as const : [
          ["salary", "급여 수령 계좌", "계좌 등록·관리", "bank"],
          ["resume", "이력서·경력", "내 이력서 관리", "clipboard"],
          ["preferences", "맞춤 설정", "관심 조건 설정", "search"],
          ["insurance", "WONDAY 보험", "보험 서비스 보기", "shield"],
        ] as const).map(([key, label, description, icon]) => <button key={key} type="button"
          data-profile-menu={key} aria-expanded={key === "insurance" || key === 'salary' && onBankingOpen ? undefined : profilePanel === key}
          onClick={() => {
            if (key === 'salary' && onBankingOpen) { onBankingOpen(); return; }
            if (key === "insurance") { onInsurance(); return; }
            setProfilePanel(key);
            if (key === "salary") onEditProfile?.("급여 수령 계좌");
            if (key === "resume") onEditProfile?.("이력서·경력");
            if (key === "preferences") onEditProfile?.("맞춤 설정");
            requestAnimationFrame(() => {
              const root = jobSection.current?.closest<HTMLElement>(".farm-profile");
              const target = root?.querySelector<HTMLElement>(key === "salary"
                ? ".farm-profile-salary-panel .farm-profile-section"
                : '[data-profile-editor="' + key + '"]');
              const screen = target?.closest<HTMLElement>(".farm-screen");
              if (!target || !screen) return;
              target.tabIndex = -1;
              target.focus({ preventScroll: true });
              screen.scrollTo({ top: screen.scrollTop + target.getBoundingClientRect().top - screen.getBoundingClientRect().top - 12, behavior: "instant" });
            });
          }}>
          <span className="farm-profile-menu-icon"><FarmIcon name={icon} /></span>
          <strong>{label}</strong><small>{description}</small>
        </button>)}
      </nav>}
      {!employer && !onBankingOpen && <div className="farm-profile-salary-panel" hidden={profilePanel !== "salary"}>{salaryAccountContent ?? (onSaveSalaryAccount && <FarmSalaryAccountCard initiallyEditing={registerSalaryAccount} value={salaryAccount} onSave={onSaveSalaryAccount} />)}</div>}
      {employer ? <section className="farm-profile-section" aria-labelledby="farm-profile-work">
        <h3 id="farm-profile-work">공고 관리</h3>
        <FarmShortcuts items={[
          ["내 공고", "grid", onManage],
          ["공고 등록", "plus", onCreate],
          ["이력서 관리", "clipboard", onResumeManagement],
        ]} />
      </section> : <div ref={jobSection} id="farm-profile-content">{children}</div>}
      {employer && !onBankingOpen && (salaryAccountContent ?? (onSaveSalaryAccount && <FarmSalaryAccountCard initiallyEditing={registerSalaryAccount} employer value={salaryAccount} onSave={onSaveSalaryAccount} />))}
      <section className="farm-profile-section" aria-labelledby="farm-profile-services" hidden={!employer}>
        <h3 id="farm-profile-services">서비스 및 계정</h3>
        <div className="farm-profile-links">
          <button className="farm-profile-insurance-link" onClick={onInsurance}><FarmIcon name="shield" />WONDAY 보험<FarmIcon name="arrow" /></button>
        </div>
      </section>
    </div>
  );
}

export function FarmJobOverview({ job, openDays, favorite, onFavoriteChange, collapsible = false, conditionsOnly = false, showTask = true }: {
  showTask?: boolean;
  conditionsOnly?: boolean;
  collapsible?: boolean;
  job: FarmJob;
  openDays: number;
  favorite?: boolean;
  onFavoriteChange?: () => void;
}) {
  const dates = [...new Set(job.dates)].sort();
  const first = dates[0];
  const last = dates.at(-1);
  const workPeriod = first && last
    ? [first, ...(first === last ? [] : [last])].map((date) => workDay.format(new Date(date + "T12:00:00+09:00"))).join(" ~ ")
    : "등록된 날짜 없음";
  const conditions = (
      <section className="farm-detail-conditions" aria-label="근무 조건">
        <div className="farm-condition-card">
          {!collapsible && !conditionsOnly && <h3>한눈에 보는 근무 조건</h3>}
          <div className="farm-condition-period">
            <span><FarmIcon name="calendar" />작업 기간</span>
            <strong>{workPeriod}</strong>
            <small>등록된 근무일 {dates.length}일{!conditionsOnly && " · 아래에서 날짜를 선택해요"}</small>
          </div>
          <dl className="farm-condition-grid">
            {([
              ["근무시간", job.scheduleSummary ?? (job.serverPosting ? "날짜별 일정 확인" : job.start + "–" + job.end), "clock", "green"],
              ["무급 휴게", job.rest, "cup", "amber"],
              ["하루 모집", `${job.count}명`, "users", "blue"],
              ["필요 경력", job.experience || "공고에 별도 안내 없음", "clipboard", "violet"],
            ] as const).map(([label, value, icon, color]) => (
              <div key={label} className="farm-condition-item">
                <dt><span className={`farm-condition-icon ${color}`}><FarmIcon name={icon} /></span>{label}</dt>
                <dd>{value}</dd>
              </div>
            ))}
          </dl>
        </div>
        {!conditionsOnly && showTask && <div className="farm-task-card">
          <h3><FarmIcon name="sprout" />이런 일을 해요</h3>
          <div className="farm-task-tags"><span>{job.crop}</span><span>{job.type}</span></div>
          <p>{job.description || "자세한 작업 내용은 고용주에게 확인해 주세요."}</p>
          {job.benefits && <div className="farm-task-benefits"><strong>복리후생·교통</strong><p>{job.benefits}</p></div>}
        </div>}
      </section>
  );
  return (
    <>
      {!conditionsOnly && <div className="farm-detail-hero">
        {onFavoriteChange && <div className="farm-detail-topline">
          <FarmFavoriteButton variant="detail" postingId={job.serverPosting ? job.id : undefined} title={job.title} selected={favorite ?? false} onClick={onFavoriteChange} />
        </div>}
        <div className="farm-detail-title">
          <div className="farm-detail-intro">
            <div className="farm-detail-labels">
              <span className="farm-detail-recruiting">{openDays > 0 ? "모집 중" : job.serverEmployerPosting ? "모집 중인 날짜 없음" : "모집 마감"}</span>
              <span className="farm-detail-type">{job.crop}{job.demoPosting && " · 예시 공고"}</span>
            </div>
            <div className="farm-detail-title-row"><h2>{job.title}</h2><FarmCropIcon crop={job.crop} /></div>
            <p><FarmIcon name="pin" />{job.place}</p>
          </div>
        </div>
        <div className="farm-detail-pay">
          <span>일급 <strong>{won.format(job.wage)}원</strong></span>
          <span>{openDays > 0 ? `${openDays}개 근무일 모집` : job.serverEmployerPosting ? "모집 중인 날짜가 없어요" : "현재 모집이 마감되었어요"}</span>
        </div>
      </div>
      }
      {collapsible ? <details className="farm-conditions-toggle" key={job.id}>
        <summary><FarmIcon name="clipboard" /><span>근무 조건 및 작업 내용</span>
          <svg viewBox="0 0 12 12" fill="currentColor" aria-hidden="true"><path d="M1 1.67h10L6 10.33Z" /></svg></summary>
        {conditions}
      </details> : conditions}
    </>
  );
}
