import CustomerInsights from "./components/CustomerInsights";
import { useEffect, useRef, useState } from "react";
import Icon from "./components/Icon";
import wooriSymbol from "./assets/woori-financial-symbol.ico";
import type { IconName } from "./components/Icon";
import { Notice, Empty } from "./components/ui";
import { demoJobs } from "./demo/fixtures";
import type { CollectionJob, Page } from "./demo/types";
import { stationName } from "./lib/presentation";
import {
  Customers,
  Reviews,
  Contracts,
  Payments,
  DecisionDialog,
} from "./pages/CustomerOperations";
import { initialCases, transitionCases } from "./demo/workflow";
import type { CaseAction, ReviewCase } from "./demo/workflow";

import AdminClaims from "./pages/AdminClaims";
import AdminCustomers from "./pages/AdminCustomers";
import AdminContracts from "./pages/AdminContracts";
import AdminDashboard from "./pages/AdminDashboard";
import AdminWeather from "./pages/AdminWeather";
import AdminAccess from "./components/AdminAccess";
import type { AdminIdentity } from "./api/adminClaimApi";
import type { PendingWeatherCollection, PendingWeatherRetry } from "./api/adminWeatherApi";
import Weather from "./pages/Weather";
import Stations from "./pages/Stations";
import OperationsDashboard from "./pages/OperationsDashboard";
import ManagementSummary from "./components/ManagementSummary";
import "./App.css";
import "./workflow.css";
import "./dashboard.css";
import "./adminClaims.css";
import "./management.css";
import "./adminAccess.css";

const navigation: {
  id: Page;
  title: string;
  subtitle: string;
  icon: IconName;
}[] = [
  {
    id: "dashboard",
    title: "대시보드",
    subtitle: "오늘 확인할 업무를 한눈에 살펴보세요.",
    icon: "grid",
  },

  {
    id: "contracts",
    title: "계약 관리",
    subtitle: "고객별 가입 계약과 보상·지급 이력을 확인하세요.",
    icon: "file",
  },
  {
    id: "claims",
    title: "보상 심사",
    subtitle: "접수 당시의 근무 약정과 취소 근거를 확인하세요.",
    icon: "folder",
  },
  {
    id: "payments",
    title: "지급 관리",
    subtitle: "승인한 접수의 금액과 대상을 확인하고 모의 지급하세요.",
    icon: "check",
  },
  {
    id: "weather",
    title: "운영 관리",
    subtitle: "기상 원본 수집 상태와 각 시도 이력을 확인하세요.",
    icon: "cloud",
  },
];
type Route = { page: Page; id: number | null; invalidId: boolean };
type PreviewMode = "normal" | "empty" | "error" | "loading";
type AccessGate = "ready" | "checking" | "unverified";
// URL에는 화면 위치만 기록한다. 접수·인증 상태를 브라우저 저장소에 보관하지 않는다.
function readRoute(): Route {
  const legacyCustomer = window.location.hash.match(/^#\/?customers(?:\/(\d+))?$/);
  if (legacyCustomer && new URLSearchParams(window.location.search).get("preview") === "1") {
    const contract = initialCases().find(item => item.claim.memberId === Number(legacyCustomer[1]));
    return { page: "contracts", id: contract?.claim.contractId ?? null, invalidId: false };
  }
  const parts = window.location.hash.replace(/^#\/?/, "").split("/");
  const [page, rawId] = parts;
  const validPage = navigation.some(item => item.id === page) || page === "stations" || page === "customers" ? page as Page : "claims";
  const id = rawId && /^[1-9]\d*$/.test(rawId) && Number.isSafeInteger(Number(rawId)) ? Number(rawId) : null;
  return { page: validPage, id, invalidId: (validPage === "claims" || validPage === "customers" || validPage === "contracts" || validPage === "weather") && (parts.length > 2 || rawId !== undefined && id === null) };
}

function RetryDialog({
  job,
  close,
  confirm,
}: {
  job: CollectionJob;
  close: () => void;
  confirm: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current!;
    element.showModal();
    return () => element.close();
  }, []);
  return (
    <dialog
      ref={dialog}
      className="confirm-dialog"
      aria-labelledby="retry-title"
      onCancel={close}
    >
      <div className="dialog-heading">
        <span className="dialog-icon">
          <Icon name="refresh" size={24} />
        </span>
        <button
          className="icon-button"
          aria-label="재시도 확인 닫기"
          onClick={close}
        >
          <Icon name="close" />
        </button>
      </div>
      <h2 id="retry-title">재시도 흐름을 확인할까요?</h2>
      <p>
        {stationName(job.stationCode)} · {job.date}
      </p>
      <Notice>
        확인하면 화면의 예시 작업만 ‘수집 중’으로 바뀝니다. 실제 API 호출이나 DB
        저장은 발생하지 않습니다.
      </Notice>
      <div className="dialog-actions">
        <button className="secondary" onClick={close}>
          취소
        </button>
        <button className="primary" onClick={confirm}>
          예시 재시도
        </button>
      </div>
    </dialog>
  );
}

export default function App() {
  const [publicPreview, setPublicPreview] = useState(false);
  const [adminMember, setAdminMember] = useState<AdminIdentity | null>(null);
  const memberRef = useRef<AdminIdentity | null>(null);
  const [accessGate, setAccessGate] = useState<AccessGate>("ready");
  const gateRef = useRef<AccessGate>("ready");
  const [sessionVisit, setSessionVisit] = useState(0);
  const [route, setRoute] = useState<Route>(readRoute);
  const [dashboardVisit, setDashboardVisit] = useState(0);
  const [weatherVisit, setWeatherVisit] = useState(0);
  const [menuVisit, setMenuVisit] = useState(0);
  const [jobs, setJobs] = useState(demoJobs);
  const [cases, setCases] = useState(initialCases);
  const [decision, setDecision] = useState<{
    id: number;
    action: CaseAction;
  } | null>(null);
  const activeDecision = cases.find((item) => item.claim.id === decision?.id);
  const act = (item: ReviewCase, action: CaseAction) =>
    setDecision({ id: item.claim.id, action });
  const [retryJob, setRetryJob] = useState<CollectionJob | null>(null);
  const [previewMode, setPreviewMode] = useState<PreviewMode>("normal");
  const [mobileMenu, setMobileMenu] = useState(false);
  const [toast, setToast] = useState("");

  const top = useRef<HTMLHeadingElement>(null);
  const [weatherRequestKeys] = useState(() => new Map<string, PendingWeatherRetry>());
  const [weatherCollectionRequests] = useState(() => new Map<number, PendingWeatherCollection>());
  const toastTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  useEffect(() => {
    const usePublicPreview = () => { if (gateRef.current !== "ready") return; memberRef.current = null; setAdminMember(null); setPublicPreview(true); };
    const observeIdentity = (event: Event) => {
      if (gateRef.current !== "ready") return;
      const member = (event as CustomEvent<AdminIdentity>).detail;
      if (!member || member.role !== "ADMIN" || !Number.isSafeInteger(member.id) || member.id <= 0 || typeof member.name !== "string") return;
      if (memberRef.current && memberRef.current.id !== member.id) {
        setSessionVisit(visit => visit + 1); setDecision(null); setRetryJob(null); setToast("");
      }
      memberRef.current = member; setAdminMember(member);
    };
    const forgetIdentity = () => { if (gateRef.current === "ready") { memberRef.current = null; setAdminMember(null); } };
    window.addEventListener("wonday-admin-public-preview", usePublicPreview);
    window.addEventListener("wonday-admin-identity", observeIdentity);
    window.addEventListener("wonday-admin-denied", forgetIdentity);
    const handler = () => {
      setRoute(readRoute());
      setPreviewMode("normal");
      setMobileMenu(false);
    };
    const closeMenu = (event: KeyboardEvent) => {
      if (event.key === "Escape") setMobileMenu(false);
    };
    window.addEventListener("hashchange", handler);
    window.addEventListener("keydown", closeMenu);
    return () => {
      window.removeEventListener("wonday-admin-public-preview", usePublicPreview);
      window.removeEventListener("wonday-admin-identity", observeIdentity);
      window.removeEventListener("wonday-admin-denied", forgetIdentity);
      window.removeEventListener("hashchange", handler);
      window.removeEventListener("keydown", closeMenu);
      if (toastTimer.current) clearTimeout(toastTimer.current);
    };
  }, []);
  function navigate(page: Page, id?: number, serverRecord = false) {
    if (page === "customers" && designPreview) {
      id = id === undefined ? undefined : cases.find(item => item.claim.memberId === id)?.claim.contractId;
      page = "contracts";
    }

    // 시연 메뉴의 고객·접수 ID는 버린다. 실제 조회 결과에서 이동할 때만 서버 ID를 유지한다.
    if (!designPreview && !serverRecord && (page === "claims" || page === "customers" || page === "contracts" || page === "weather") && route.page !== page) id = undefined;
    if (page === "dashboard") setDashboardVisit((visit) => visit + 1);
    window.location.hash = `${page}${id ? `/${id}` : ""}`;
    setPreviewMode("normal");
    setMobileMenu(false);
    if (route.page !== page || (route.id !== null && id === undefined)) {
      window.scrollTo({ top: 0 });
      top.current?.focus({ preventScroll: true });
    }
  }
  function notify(message: string) {
    setToast(message);
    if (toastTimer.current) clearTimeout(toastTimer.current);
    toastTimer.current = setTimeout(() => setToast(""), 5500);
  }
  function startAdminAccess() {
    gateRef.current = "checking"; setAccessGate("checking"); memberRef.current = null; setAdminMember(null);
    setSessionVisit(visit => visit + 1); setDecision(null); setRetryJob(null); setToast("");
    // 미확인 기상 요청 키는 관리자 ID별로 유지한다. 인증 실패로 새 키를 발급하지 않는다.
  }
  function showAdminPreview() {
    const url = new URL(window.location.href); url.searchParams.set("preview", "1"); url.hash = "dashboard";
    window.history.replaceState(null, "", url); setRoute(readRoute()); setPublicPreview(true);
    gateRef.current = "ready"; setAccessGate("ready"); setSessionVisit(visit => visit + 1);
    setDecision(null); setRetryJob(null); setToast("");
  }
  function connectedAdmin(member: AdminIdentity, sameContext: boolean) {
    const url = new URL(window.location.href); url.searchParams.delete("preview");
    for (const key of ["weatherStation", "weatherDate", "weatherLocation"]) url.searchParams.delete(key);
    url.hash = sameContext ? "customers" : readRoute().page;
    window.history.replaceState(null, "", url); setRoute(readRoute()); setPublicPreview(false);
    memberRef.current = member; setAdminMember(member); gateRef.current = "ready"; setAccessGate("ready");
    setSessionVisit(visit => visit + 1);
  }
  function unknownAdmin() { memberRef.current = null; setAdminMember(null); gateRef.current = "unverified"; setAccessGate("unverified"); }
  // 시연은 메모리에서만 실행한다. 성공을 임의 생성하거나 서버 호출처럼 보이지 않게 한다.
  function confirmRetry() {
    if (!retryJob) return;
    setJobs((current) =>
      current.map((job) =>
        job.id !== retryJob.id || job.state !== "FAILED"
          ? job
          : {
              ...job,
              state: "RUNNING",
              errorCode: null,
              updatedAt: "2026-11-28T18:12:00+09:00",
              attempts: [
                ...job.attempts,
                {
                  number: job.attempts.length + 1,
                  trigger: "RETRY",
                  state: "RUNNING",
                  startedAt: "2026-11-28T18:12:00+09:00",
                  errorCode: null,
                },
              ],
            },
      ),
    );
    setRetryJob(null);
    notify(
      "예시 작업이 수집 중으로 바뀌었어요. 실제 수집 요청은 보내지 않았습니다.",
    );
  }
  const designPreview = publicPreview || new URLSearchParams(window.location.search).get("preview") === "1";
  const livePage = accessGate === "ready" && !designPreview && (route.page === "dashboard" || route.page === "claims" || route.page === "customers" || route.page === "contracts" || route.page === "weather" || route.page === "stations");
  const page = navigation.find((item) => item.id === route.page) ?? (route.page === "customers" ? {
    title: "고객 관리", subtitle: "보험 가입 전 회원까지 검색하고 계약·접수 내역을 확인하세요.",
  } : {
    title: "관측소 기준정보",
    subtitle: "운영 관리를 위한 고정 경기 24개 관측소입니다.",
  });
  return (
    <div className={`admin-shell ${route.page === "dashboard" ? "dashboard-shell" : "management-shell"}`}>
      <a
        className="skip-link"
        href="#main-content"
        onClick={(event) => {
          event.preventDefault();
          document.getElementById("main-content")?.focus();
        }}
      >
        본문으로 바로가기
      </a>
      {mobileMenu && (
        <button
          className="nav-backdrop"
          aria-label="메뉴 닫기"
          onClick={() => setMobileMenu(false)}
        />
      )}
      <aside className={`sidebar ${mobileMenu ? "sidebar-open" : ""}`}>
        <button
          className="brand"
          onClick={() => navigate("dashboard")}
          aria-label="WONDAY 대시보드"
        >
          <img className="brand-symbol" src={wooriSymbol} alt="우리금융" width={38} height={38} />
          <span>
            WONDAY<small>INSURANCE OPERATIONS</small>
          </span>
        </button>
        <div className="workspace">
          <span className="workspace-symbol">
            <Icon name="folder" size={17} />
          </span>
          <div>
            <strong>우리 WON데이 보험</strong>
            <small>보험 운영 워크스페이스</small>
          </div>
        </div>
        <span className="nav-label">WORKSPACE</span>
        <nav aria-label="관리자 메뉴">
          {navigation.map((item) => (
            <button
              key={item.id}
              className={route.page === item.id ? "active" : ""}
              aria-current={route.page === item.id ? "page" : undefined}
              onClick={() => {
                setMenuVisit(visit => visit + 1);
                if (item.id === "weather") {
                  const url = new URL(window.location.href);
                  for (const key of ["weatherStation", "weatherDate", "weatherLocation"]) url.searchParams.delete(key);
                  window.history.replaceState(null, "", url);
                  setWeatherVisit(visit => visit + 1);
                }
                navigate(item.id);
                setRoute(readRoute());
              }}
            >
              <Icon name={item.icon} />
              <span>{item.title}</span>
              {route.page === item.id && <span className="nav-active-dot" />}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="admin-profile">
            <span className="avatar profile-avatar">관</span>
            <div>
              <strong>{accessGate !== "ready" ? "접속 확인 필요" : livePage ? "관리자 조회" : "시연 관리자"}</strong>
              <small>{livePage ? "서버 고객·접수 조회" : "퍼블리싱 미리보기"}</small>
            </div>

          </div>
        </div>
      </aside>
      <div className="admin-main">
        <AdminAccess member={adminMember} contextKey={`${route.page}/${route.id ?? ""}`} preview={!livePage}
          onStart={startAdminAccess} onConnected={connectedAdmin} onUnknown={unknownAdmin} onPreview={showAdminPreview}
          onDisconnected={() => { memberRef.current = null; setAdminMember(null); showAdminPreview(); }} />

        <main key={`${sessionVisit}:${menuVisit}`} id="main-content" className={`main-content ${(route.page === "contracts" || (!livePage && route.page === "stations")) ? "contract-page" : ""} ${!livePage && route.page === "customers" && route.id === null ? "customer-list-balanced" : ""}`} tabIndex={-1}>
          {accessGate !== "ready" ? <section className="panel admin-session-gate"><p role="status">{accessGate === "checking" ? "관리자 접속 상태를 확인하고 있어요." : "관리자 접속 결과를 확인해야 해요. 상단에서 접속 상태를 확인하거나 다시 접속해 주세요."}</p></section> : <>
          {!livePage && <Notice tone="amber">합성 데이터 시연 · 실제 고객·계약·접수 데이터가 아닙니다. 화면의 처리는 서버에 저장되지 않습니다.</Notice>}
          <div className="page-heading">
            <div>
              {route.page === "dashboard" && (
                <button
                  className="icon-button mobile-menu-button"
                  aria-label="메뉴 열기"
                  aria-expanded={mobileMenu}
                  onClick={() => setMobileMenu(!mobileMenu)}
                >
                  <Icon name="menu" />
                </button>
              )}
              <h1 ref={top} tabIndex={-1}>
                {route.page === "dashboard" ? "DASHBOARD" : page.title}
              </h1>
              {route.page !== "dashboard" && <p>{page.subtitle}</p>}
            </div>
            {route.page !== "dashboard" && !livePage && <span className="reference-date">
              <Icon name="clock" size={15} /> 시연 기준 2026.11.29
            </span>}
          </div>
          {!livePage && route.page !== "dashboard" && route.page !== "contracts" && route.page !== "claims" && route.page !== "payments" && route.page !== "weather" && route.page !== "stations" && <ManagementSummary page={route.page} cases={cases} jobs={jobs} navigate={navigate} />}
          {!livePage && route.page === "customers" && route.id === null && <CustomerInsights cases={cases} navigate={navigate} />}
          {livePage && route.page === "dashboard" ? (
            <AdminDashboard key={dashboardVisit} onNavigate={(page, id) => navigate(page, id, true)} />
          ) : livePage && route.page === "claims" ? (
            <AdminClaims selectedId={route.id} invalidId={route.invalidId}
              onSelect={id => navigate("claims", id)} onBack={() => navigate("claims")} />
          ) : livePage && route.page === "customers" ? (
            <AdminCustomers selectedId={route.id} invalidId={route.invalidId} onSelect={id => navigate("customers", id)}
              onBack={() => navigate("customers")} onContractSelect={id => navigate("contracts", id, true)} onClaimSelect={id => navigate("claims", id, true)} />
          ) : livePage && route.page === "contracts" ? (
            <AdminContracts selectedId={route.id} invalidId={route.invalidId} onSelect={id => navigate("contracts", id)} onBack={() => navigate("contracts")}
              onCustomerSelect={id => navigate("customers", id, true)} onClaimSelect={id => navigate("claims", id, true)} />
          ) : livePage && (route.page === "weather" || route.page === "stations") ? (
            <AdminWeather key={weatherVisit} selectedId={route.id} invalidId={route.invalidId} catalogOnly={route.page === "stations"} requestKeys={weatherRequestKeys} collectionRequests={weatherCollectionRequests}
              onSelect={id => navigate("weather", id, true)} onBack={() => navigate("weather")} onCatalog={() => navigate("stations")} />
          ) : previewMode === "empty" ? (
            <section className="panel">
              <Empty
                title="표시할 자료가 없어요"
                description="아직 자료가 없는 상황의 화면 시안입니다."
                action={
                  <button
                    className="secondary"
                    onClick={() => setPreviewMode("normal")}
                  >
                    예시 데이터 보기
                  </button>
                }
              />
            </section>
          ) : previewMode === "error" ? (
            <section className="panel error-state" role="alert">
              <span className="empty-icon icon-red">
                <Icon name="alert" size={29} />
              </span>
              <h2>자료를 불러오지 못했어요</h2>
              <p>
                잠시 후 다시 시도해 주세요. 화면 오류를 확인하기 위한
                예시입니다.
              </p>
              <button
                className="secondary"
                onClick={() => setPreviewMode("normal")}
              >
                <Icon name="refresh" size={16} /> 다시 보기
              </button>
            </section>
          ) : previewMode === "loading" ? (
            <section
              className="panel loading-state"
              role="status"
              aria-label="자료 불러오는 중"
            >
              <div className="skeleton skeleton-title" />
              {[0, 1, 2, 3].map((item) => (
                <div className="skeleton skeleton-row" key={item} />
              ))}
              <p>자료를 불러오는 중이에요.</p>
            </section>
          ) : (
            <>
              {route.page === "dashboard" && (
                <OperationsDashboard key={dashboardVisit} cases={cases} jobs={jobs} navigate={navigate} act={act} />
              )}
              {route.page === "customers" && <Customers cases={cases} selected={route.id} navigate={navigate} />}
              {route.page === "claims" && <Reviews cases={cases} selected={route.id} navigate={navigate} act={act} />}
              {route.page === "contracts" && (
                <Contracts key={route.id ?? "contract-list"}
                  cases={cases}
                  selected={route.id}
                  navigate={navigate}
                />
              )}
              {route.page === "payments" && (
                <Payments
                  cases={cases}
                  selected={route.id}
                  navigate={navigate}
                  act={act}
                />
              )}
              {route.page === "weather" && (
                <>
                  <Weather
                    jobs={jobs}
                    selected={route.id}
                    navigate={navigate}
                    retry={setRetryJob}
                  />
                </>
              )}
              {route.page === "stations" && <Stations />}
            </>
          )}
          <footer className="content-footer">
            <span>© 2026 WONDAY · 보험 운영</span>
            <span>{livePage ? "보험 운영 자료 조회" : "예시 데이터 · 서버 API 연결 전"}</span>
          </footer>
          </>}
        </main>
      </div>
      {!livePage && decision && activeDecision && (
        <DecisionDialog
          key={`${decision.id}-${decision.action}`}
          item={activeDecision}
          action={decision.action}
          close={() => setDecision(null)}
          confirm={(reason) => {
            setCases((items) =>
              transitionCases(
                items,
                decision.id,
                decision.action,
                reason,
                new Date().toISOString(),
              ),
            );
            notify(
              decision.action === "APPROVE"
                ? "예시 접수가 승인되어 지급 대기로 이동했어요."
                : decision.action === "REJECT"
                  ? "예시 접수를 반려하고 사유를 기록했어요."
                  : "모의 지급을 완료했어요. 실제 송금은 발생하지 않았습니다.",
            );
            setDecision(null);
          }}
        />
      )}
      {!livePage && retryJob && (
        <RetryDialog
          job={retryJob}
          close={() => setRetryJob(null)}
          confirm={confirmRetry}
        />
      )}
      <div className={`toast ${toast ? "toast-visible" : ""}`} role="status">
        {toast && (
          <>
            <Icon name="info" size={18} />
            {toast}
          </>
        )}
      </div>
    </div>
  );
}
