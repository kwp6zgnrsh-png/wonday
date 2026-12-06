import {DayCollectionProvider,DayCollectionControls,DayIntakeFeedback} from "./components/DayCollection";
import { useEffect, useRef, useState } from "react";
import Icon from "./components/Icon";
import wooriSymbol from "./assets/woori-financial-symbol.ico";
import type { IconName } from "./components/Icon";
import type { Page } from "./demo/types";
import AdminWorkspace from "./pages/AdminWorkspace";
import Guide, { GuideContents } from "./pages/Guide";
import ActivityLogs from "./pages/ActivityMonitor";
import ActivityAudit from "./pages/ActivityAudit";

import AdminDashboard from "./pages/AdminDashboard";
import type { PendingWeatherRetry } from "./api/adminWeatherApi";
import "./App.css";
import "./workflow.css";
import "./dashboard.css";
import "./adminClaims.css";
import "./management.css";
import "./operationsPresentation.css";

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
    id: "weather",
    title: "기상자료 관리",
    subtitle: "기상 원본 수집 상태와 각 시도 이력을 확인하세요.",
    icon: "cloud",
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
  { id: "activity", title: "활동 로그", subtitle: "서비스의 처리 흐름과 오류를 실시간으로 확인하세요.", icon: "clock" },
  { id: "guide", title: "유지보수 가이드", subtitle: "날씨보험 모델의 학습·검증과 운영 유지보수 기준을 확인하세요.", icon: "file" },
];
type Route = { page: Page; id: number | null; invalidId: boolean; audit: boolean };
// URL에는 화면 위치만 기록한다. 접수·인증 상태를 브라우저 저장소에 보관하지 않는다.
function readRoute(): Route {
  // 이전 preview 링크도 같은 기본 화면으로 연다. 날짜·관측소 등 다른 조건과 해시는 보존한다.
  const current = new URL(window.location.href);
  if (current.searchParams.has("preview")) {
    current.searchParams.delete("preview");
    window.history.replaceState(window.history.state, "", current.pathname + current.search + current.hash);
  }
  const parts = window.location.hash.replace(/^#\/?/, "").split("/");
  const [page, rawId] = parts;
  const validPage = navigation.some(item => item.id === page) || page === "stations" || page === "customers" ? page as Page : "claims";
  const id = rawId && /^[1-9]\d*$/.test(rawId) && Number.isSafeInteger(Number(rawId)) ? Number(rawId) : null;
  return { page: validPage, id, audit: validPage === "activity" && rawId === "audit" && parts.length === 2, invalidId: (validPage === "claims" || validPage === "customers" || validPage === "contracts" || validPage === "weather") && (parts.length > 2 || rawId !== undefined && id === null) };
}

export default function App() {
  const [route,setRoute] = useState<Route>(readRoute);
  const [dashboardVisit,setDashboardVisit] = useState(0);
  const [menuVisit,setMenuVisit] = useState(0);
  const [guideSection,setGuideSection] = useState("guide-intro");
  function jumpGuide(id:string) {
    setGuideSection(id);
    window.dispatchEvent(new window.CustomEvent("guide:navigate", {detail:id}));
    const element=document.getElementById(id);
    element?.scrollIntoView({behavior:"smooth",block:"start"});
    element?.focus({preventScroll:true});
  }
  const [mobileMenu,setMobileMenu] = useState(false);
  const top = useRef<HTMLHeadingElement>(null);
  const [weatherRequestKeys] = useState(()=>new Map<string,PendingWeatherRetry>());
  useEffect(()=>{
    const handler=()=>{setRoute(readRoute());setMobileMenu(false);};
    const escape=(event:KeyboardEvent)=>{if(event.key==="Escape")setMobileMenu(false);};
    window.addEventListener("hashchange",handler);window.addEventListener("keydown",escape);
    return ()=>{window.removeEventListener("hashchange",handler);window.removeEventListener("keydown",escape);};
  },[]);
  function navigate(page:Page,id?:number){
    if(page==="dashboard")setDashboardVisit(value=>value+1);
    window.location.hash=`${page}${id?`/${id}`:""}`;
    setRoute(readRoute());setMobileMenu(false);
    if(route.page!==page || route.id!==id){window.scrollTo({top:0});top.current?.focus({preventScroll:true});}
  }
  const page = navigation.find((item) => item.id === route.page) ?? (route.page === "customers" ? {
    title: "고객 관리",
    subtitle: "고객 정보와 가입 계약·보상 접수 이력을 확인하세요.",
  } : {
    title: "관측소 기준정보",
    subtitle: "보험 서버에 등록된 관측소 기준정보를 확인하세요.",
  });
  return (
    <DayCollectionProvider enabled={["dashboard","weather","claims"].includes(route.page)}><div className={`admin-shell ${route.page === "dashboard" ? "dashboard-shell" : "management-shell"}`}>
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
        {route.page === "guide" && <GuideContents active={guideSection} onSelect={jumpGuide}/>}
        <div className="sidebar-bottom">
          <div className="admin-profile">
            <span className="avatar profile-avatar">관</span>
            <div>
              <strong>관리자 조회</strong>
              <small>서버 고객·접수 조회</small>
            </div>

          </div>
        </div>
      </aside>
      <div className="admin-main">

        <main key={menuVisit} id="main-content" className={`main-content ${route.page === "contracts" || route.page === "stations" ? "contract-page" : ""} ${route.page === "customers" && route.id === null ? "customer-list-balanced" : ""}`} tabIndex={-1}>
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
                {route.page === "dashboard" ? "DASHBOARD" : route.audit ? "담당자별 감사 이력" : page.title}
              </h1>
              {route.page !== "dashboard" && <p>{route.audit ? "담당자와 기간별로 처리 이력과 상태 변경을 확인하세요." : page.subtitle}</p>}
            </div>
            {route.page==="claims"&&<DayCollectionControls/>}
          </div>
          {route.page==="claims"&&<DayIntakeFeedback/>}
          {route.page === "activity" ? route.audit ? <ActivityAudit navigate={navigate}/> : <ActivityLogs navigate={navigate}/> : route.page === "guide" ? <Guide onTop={()=>jumpGuide("guide-intro")} onSectionChange={setGuideSection}/> : route.page === "dashboard" ? (
            <AdminDashboard key={dashboardVisit} onNavigate={(page, id) => navigate(page, id)} />
          ) : (
            <AdminWorkspace key={route.page} page={route.page} selected={route.id} invalidId={route.invalidId} navigate={navigate} requestKeys={weatherRequestKeys}/>
          )}

        </main>
      </div>
    </div></DayCollectionProvider>
  );
}
