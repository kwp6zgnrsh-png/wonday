import CustomerInsights from "./components/CustomerInsights";
import { useEffect, useRef, useState } from "react";
import Icon from "./components/Icon";
import wooriSymbol from "./assets/woori-financial-symbol.ico";
import type { IconName } from "./components/Icon";
import { Badge, Notice, Empty } from "./components/ui";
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
import Weather from "./pages/Weather";
import Stations from "./pages/Stations";
import OperationsDashboard from "./pages/OperationsDashboard";
import ManagementSummary from "./components/ManagementSummary";
import "./App.css";
import "./workflow.css";
import "./dashboard.css";
import "./adminClaims.css";
import "./management.css";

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
    id: "customers",
    title: "고객 관리",
    subtitle: "보험 고객의 가입 계약과 보상 접수를 살펴보세요.",
    icon: "folder",
  },
  {
    id: "contracts",
    title: "계약 관리",
    subtitle: "가입 계약과 연결된 보상 접수를 확인하세요.",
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
// URL에는 화면 위치만 기록한다. 접수·인증 상태를 브라우저 저장소에 보관하지 않는다.
function readRoute(): Route {
  const parts = window.location.hash.replace(/^#\/?/, "").split("/");
  const [page, rawId] = parts;
  const validPage = navigation.some(item => item.id === page) || page === "stations" ? page as Page : "claims";
  const id = rawId && /^[1-9]\d*$/.test(rawId) && Number.isSafeInteger(Number(rawId)) ? Number(rawId) : null;
  return { page: validPage, id, invalidId: (validPage === "claims" || validPage === "customers" || validPage === "contracts") && (parts.length > 2 || rawId !== undefined && id === null) };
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
  const [route, setRoute] = useState<Route>(readRoute);
  const [dashboardVisit, setDashboardVisit] = useState(0);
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
  const [options, setOptions] = useState(false);
  const top = useRef<HTMLHeadingElement>(null);
  const toastTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  useEffect(() => {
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
      window.removeEventListener("hashchange", handler);
      window.removeEventListener("keydown", closeMenu);
      if (toastTimer.current) clearTimeout(toastTimer.current);
    };
  }, []);
  function navigate(page: Page, id?: number, serverRecord = false) {
    // 시연 메뉴의 고객·접수 ID는 버린다. 실제 조회 결과에서 이동할 때만 서버 ID를 유지한다.
    if (!designPreview && !serverRecord && (page === "claims" || page === "customers" || page === "contracts") && route.page !== page) id = undefined;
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
  const designPreview = new URLSearchParams(window.location.search).get("preview") === "1";
  const livePage = !designPreview && (route.page === "dashboard" || route.page === "claims" || route.page === "customers" || route.page === "contracts");
  const page = navigation.find((item) => item.id === route.page) ?? {
    title: "관측소 기준정보",
    subtitle: "운영 관리를 위한 고정 경기 24개 관측소입니다.",
  };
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
              onClick={() => navigate(item.id)}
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
              <strong>{livePage ? "관리자 조회" : "시연 관리자"}</strong>
              <small>{livePage ? "서버 고객·접수 조회" : "퍼블리싱 미리보기"}</small>
            </div>

          </div>
        </div>
      </aside>
      <div className="admin-main">
        {route.page !== "dashboard" && <header className="topbar">
          <div className="breadcrumb">
            <button
              className="icon-button mobile-menu-button"
              aria-label="메뉴 열기"
              aria-expanded={mobileMenu}
              onClick={() => setMobileMenu(!mobileMenu)}
            >
              <Icon name="menu" />
            </button>
            <span>보험 운영</span>
            <Icon name="chevron" size={13} />
            <strong>{page.title}</strong>
          </div>
          <div className="topbar-right">
            <span className="timezone">GMT+9</span>
            <span className="topbar-divider" />
            <span className="live-label">
              <i /> {livePage ? "서버 자료 조회" : "화면 미리보기"}
            </span>
          </div>
        </header>}
        <main id="main-content" className={`main-content ${!livePage && route.page === "customers" && route.id === null ? "customer-list-balanced" : ""}`} tabIndex={-1}>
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
          {!livePage && route.page !== "dashboard" && <ManagementSummary page={route.page} cases={cases} jobs={jobs} navigate={navigate} />}
          {!livePage && route.page === "customers" && route.id === null && <CustomerInsights cases={cases} navigate={navigate} />}
          {!livePage && <div className="preview-banner">
            <span>
              <Badge tone="blue">시연 모드</Badge>
              <span>예시 데이터 · 실제 승인·송금 없음</span>
            </span>
            <button
              className="text-button"
              onClick={() => setOptions(!options)}
              aria-expanded={options}
            >
              시안 옵션 <Icon name={options ? "close" : "menu"} size={15} />
            </button>
          </div>}
          {!livePage && options && (
            <section className="preview-options" aria-label="시안 표시 옵션">
              <div>
                <strong>화면 상태 확인</strong>
                <div className="segmented">
                  {(
                    [
                      ["normal", "정상"],
                      ["empty", "자료 없음"],
                      ["error", "조회 실패"],
                      ["loading", "로딩"],
                    ] as const
                  ).map(([value, label]) => (
                    <button
                      key={value}
                      aria-pressed={previewMode === value}
                      className={previewMode === value ? "active" : ""}
                      onClick={() => setPreviewMode(value)}
                    >
                      {label}
                    </button>
                  ))}
                </div>
              </div>
              <button
                className="secondary small"
                onClick={() => {
                  setJobs(demoJobs);
                  setCases(initialCases());
                  setPreviewMode("normal");
                  notify("시연 데이터를 처음 상태로 되돌렸어요.");
                }}
              >
                <Icon name="refresh" size={14} /> 시연 초기화
              </button>
            </section>
          )}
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
                <Contracts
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
                  <div className="operations-links">
                    <button
                      className="secondary"
                      onClick={() => navigate("stations")}
                    >
                      관측소 기준정보 보기
                    </button>
                    <span>
                      기상 수집·관측소 정보는 보상 심사를 지원하는 보조
                      업무입니다.
                    </span>
                  </div>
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
            <span>{livePage ? "고객·가입 계약·보상 접수 서버 조회" : "예시 데이터 · 서버 API 연결 전"}</span>
          </footer>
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
