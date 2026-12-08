import {useFarmScrollMemory} from "../domains/farm/hooks/useFarmScrollMemory";
import AutoDemo from "./demo/LiveAutoDemo";
import {useFarmNotifications} from "../domains/farm/hooks/useFarmNotifications";
import FarmServerHomeJobs from "../domains/farm/components/FarmServerHomeJobs";
import FarmNotifications from "../domains/farm/components/FarmNotifications";
import type {NotificationItem} from "../domains/farm/api/farmNotificationApi";
import InsuranceConsultation from "../domains/insurance/components/InsuranceConsultation";
import InsuranceAccountCard from "../domains/insurance/components/InsuranceAccountCard";
import InsuranceConsentDraftSummary from "../domains/insurance/components/InsuranceConsentDraftSummary";
import WeatherCoverageGuide from "../domains/insurance/components/WeatherCoverageGuide";
import FarmJobCreate from "../domains/farm/components/FarmJobCreate";
import { useFarmJobCreation } from "../domains/farm/hooks/useFarmJobCreation";
import { useInsuranceAuth } from "../domains/insurance/hooks/useInsuranceAuth";
import type { InsuranceSessionMember } from "../domains/insurance/api/insuranceAuthApi";
import { InsuranceLogin, InsuranceSignup, InsuranceAuthMessage } from "../domains/insurance/components/InsuranceAuth";
import IphoneDock from "./components/IphoneDock";
import IphoneHomeWidgets from "./components/IphoneHomeWidgets";
import WooriBankingApp from "../domains/banking/WooriBankingApp";
import BankTransactionNotification from "../domains/banking/BankTransactionNotification";
import wonBankingIcon from "../domains/banking/assets/won-banking-icon.png";
import wonGlobalIcon from "../domains/banking/assets/won-global-icon.png";
import FarmEmployerPostingDetail, { FarmEmployerQueryNotice } from "../domains/farm/components/FarmEmployerPostingDetail";
import { useFarmEmployerJobs } from "../domains/farm/hooks/useFarmEmployerJobs";
import { employerPostingCard } from "../domains/farm/model/farmEmployerJobPresentation";
import FarmApplicantSchedule from "../domains/farm/components/FarmApplicantSchedulePanel";
import FarmWorkManagement from "../domains/farm/components/FarmWorkManagement";
import FarmServerSalaryAccountCard from "../domains/farm/components/FarmServerSalaryAccountCard";

import FarmSignup from "../domains/farm/components/FarmSignup";
import FarmLogin from "../domains/farm/components/FarmLogin";
import { useFarmConditionConfirmation } from "../domains/farm/hooks/useFarmConditionConfirmation";
import { useFarmChangeReason } from "../domains/farm/hooks/useFarmChangeReason";
import { useFarmSelection } from "../domains/farm/hooks/useFarmSelection";
import { useFarmRecruitmentClose } from "../domains/farm/hooks/useFarmRecruitmentClose";
import { useFarmEarlyEnd } from "../domains/farm/hooks/useFarmEarlyEnd";
import { useFarmScheduleUpdate } from "../domains/farm/hooks/useFarmScheduleUpdate";
import { useFarmWorkCompletion } from "../domains/farm/hooks/useFarmWorkCompletion";
import { useFarmWorkCancellation } from "../domains/farm/hooks/useFarmWorkCancellation";
import { useFarmWorkCancelAll } from "../domains/farm/hooks/useFarmWorkCancelAll";
import FarmServerResume from "../domains/farm/components/FarmServerResume";
import {useFarmResume} from "../domains/farm/hooks/useFarmResume";
import { useFarmAuth } from "../domains/farm/hooks/useFarmAuth";
import { useFarmInsuranceGuide } from "../domains/farm/hooks/useFarmInsuranceGuide";
import {useFarmFavorites} from "../domains/farm/hooks/useFarmFavorites";
import {FarmFavoriteContext} from "../domains/farm/model/farmFavoriteContext";
import FarmFavoriteNotice from "../domains/farm/components/FarmFavoriteNotice";
import FarmServerFavorites from "../domains/farm/components/FarmServerFavorites";
import FarmApplicationHistory, { ApplicationQueryError } from "../domains/farm/components/FarmApplicationHistory";
import { useFarmApplicationWithdrawal } from "../domains/farm/hooks/useFarmApplicationWithdrawal";
import { useFarmApplicationCount } from "../domains/farm/hooks/useFarmApplicationHistory";
import { isApplicationSessionError } from "../domains/farm/api/farmApplicationHistoryApi";
import { useFarmPostingList } from "../domains/farm/hooks/useFarmJobQuery";
import { postingCard } from "../domains/farm/model/farmJobPresentation";
import FarmPostingDetail from "../domains/farm/components/FarmPostingDetail";
import { FarmPostingQueryNotice, FarmPostingQueryPages } from "../domains/farm/components/FarmPostingQueryState";
import FarmServerSearchControls from "../domains/farm/components/FarmServerSearchControls";
import { emptyServerSearch } from "../domains/farm/model/farmServerSearch";
import FarmServerRegionMap from "../domains/farm/components/FarmServerRegionMap";
import type { FarmServerSearch } from "../domains/farm/model/farmServerSearch";
import {useFarmPreferences} from "../domains/farm/hooks/useFarmPreferences";
import {emptyPreferences,hasPreferences,preferencesSearch} from "../domains/farm/api/farmPreferencesApi";
import {FarmPreferencesEditor,FarmMatchedJobs} from "../domains/farm/components/FarmServerPreferences";
import { useFarmPostingRegion } from "../domains/farm/hooks/useFarmPostingRegion";
import { useFarmWorkGroupUpdate } from "../domains/farm/hooks/useFarmWorkGroupUpdate";
import { useFarmScheduleCancellation } from "../domains/farm/hooks/useFarmScheduleCancellation";
import { useCallback, useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import "./App.css";
import wooriSymbol from "../shared/assets/woori-financial-symbol.ico";
import agriworkLogo from "../domains/farm/assets/agriwork-logo.svg";
import agriworkSymbol from "../domains/farm/assets/agriwork-symbol.png";
import { agriworkName } from "../domains/farm/model/agriworkBrand";
import InsurancePlatformLink from "../domains/insurance/components/InsurancePlatformLink";
import type { PlatformLinkStatus } from "../domains/insurance/api/insurancePlatformLinkApi";
import EnrollmentProgress from "../domains/insurance/components/EnrollmentProgress";
import { enrollmentSteps } from "../domains/insurance/model/enrollmentSteps";
import InsuranceEnrollment from "../domains/insurance/components/InsuranceEnrollment";
import InsuranceContractList from "../domains/insurance/components/InsuranceContractList";
import InsuranceContractCount from "../domains/insurance/components/InsuranceContractCount";
import InsuranceClaimCount from "../domains/insurance/components/InsuranceClaimCount";
import InsuranceClaimList from "../domains/insurance/components/InsuranceClaimList";
import InsuranceSalaryReward from "../domains/insurance/components/InsuranceSalaryReward";
import { useInsuranceClaims } from "../domains/insurance/hooks/useInsuranceClaims";
import { contractTime } from "../domains/insurance/model/insuranceContractPresentation";
import type { InsuranceContract } from "../domains/insurance/api/insuranceContractApi";
import { dialogDescriptions, farmScreenDescriptions, insuranceScreenDescriptions } from "./screenGuide";
import { PolicyPaymentCard } from "../domains/insurance/components/PolicyPaymentCard";
import PremiumPaymentForm from "../domains/insurance/components/PremiumPaymentForm";
import ClaimGuide from "../domains/insurance/components/ClaimGuide";
import ClaimDocuments from "../domains/insurance/components/ClaimDocuments";
import ServerClaims from "../domains/insurance/components/ServerClaims";
import type { ClaimCategory } from "../domains/insurance/components/ClaimGuide";
import InsuranceIcon from "../domains/insurance/components/InsuranceIcon";
import InsuranceProducts from "../domains/insurance/components/InsuranceProducts";
import InsuranceProductDetail from "../domains/insurance/components/InsuranceProductDetail";
import TodayWeather, { WorkplaceWeather } from "../domains/weather/TodayWeather";
import { defaultWeatherRegion } from "../domains/weather/gyeonggiRegions";
import type { GyeonggiRegion } from "../domains/weather/gyeonggiRegions";
import FarmIcon from "../domains/farm/components/FarmIcon";
import { FarmHome, FarmJobCard, FarmJobList, FarmJobOverview, FarmProfile } from "../domains/farm/components/FarmDiscovery";
import type { FarmJob as Job } from "../domains/farm/components/FarmDiscovery";
import FarmProfileJobs from "../domains/farm/components/FarmProfileJobs";
import FarmApplicationBanner from "../domains/farm/components/FarmApplicationBanner";
import FarmScrollTop from "../domains/farm/components/FarmScrollTop";
import { cancelWorkerWork, workerCancellationBlockedReason } from "../domains/farm/model/farmWorkActions";
import type { FarmWork } from "../domains/farm/model/farmWorkActions";
import FarmWorkplaceMap from "../domains/farm/components/FarmWorkplaceMap";
import { emptyFarmFilters, emptyFarmSearchFilters, hasFarmFilters, normalizeFarmFilters, normalizeFarmSearchFilters, searchFarmJobs } from "../domains/farm/model/farmSearch";
import type { FarmBrowseMode, FarmFilters, FarmProfilePage, FarmSearchFilters } from "../domains/farm/model/farmSearch";
import { addRegionalDemoJobs, normalizeRegionalDemoJob } from "../domains/farm/model/farmRegionalJobs";
import "../domains/farm/styles/Farm.css";
import { initialInstallment, samplePolicies } from "../domains/insurance/model/insurancePolicies";
import type { PaymentMethod, Policy } from "../domains/insurance/model/insurancePolicies";

type Work = FarmWork;
type FarmScreenState = {
  tab: string;
  detailId: number | null;
  workId: string | null;
  selected: string[];
  mode: FarmBrowseMode;
  filters: FarmFilters;
  searchFilters: FarmSearchFilters;
  profilePage: FarmProfilePage;
  statusFilter: string;
};
const seed: Job[] = [
  {
    id: 1,
    title: "햇살 아래, 사과 수확 함께해요",
    crop: "사과",
    cropGroup: "과수",
    type: "노지 수확",
    place: "경기 이천시 장호원읍",
    wage: 120000,
    count: 3,
    dates: ["2026-11-23", "2026-11-24", "2026-11-25"],
    start: "08:00",
    end: "17:00",
    rest: "12:00–13:00",
    experience: "경력 무관",
    description:
      "잘 익은 사과를 수확하고 선별하는 작업입니다. 장갑과 편안한 작업화를 준비해 주세요.",
  },
  {
    id: 2,
    title: "싱그러운 딸기 농장의 하루",
    crop: "딸기",
    cropGroup: "채소",
    type: "시설 수확",
    place: "경기 평택시 진위면",
    wage: 110000,
    count: 2,
    dates: ["2026-11-24", "2026-11-26"],
    start: "09:00",
    end: "17:00",
    rest: "12:00–13:00",
    experience: "신입·초보 가능",
    description: "하우스 안에서 딸기 수확과 포장을 함께합니다.",
  },
  {
    id: 3,
    title: "우리 밭에 새싹을 심는 일",
    crop: "배추",
    cropGroup: "채소",
    type: "노지 정식",
    place: "경기 양평군 양서면",
    wage: 130000,
    count: 4,
    dates: ["2026-11-25", "2026-11-27"],
    start: "08:00",
    end: "16:00",
    rest: "12:00–13:00",
    experience: "경력 필요",
    description: "배추 모종을 심고 주변을 정리하는 작업입니다.",
  },
];
const previousDemoPlaces: Partial<Record<number, string>> = {
  1: "경북 영주시 풍기읍",
  2: "충남 논산시 연무읍",
  3: "전남 해남군 삼산면",
};

function updateDemoJobPlace(job: Job): Job {
  const example = seed.find((item) => item.id === job.id);
  if (example && job.place === previousDemoPlaces[job.id])
    return { ...job, place: example.place };
  return job;
}

function withAvailableDemoDates(job: Job): Job {
  const normalized = updateDemoJobPlace(job);
  const example = seed.find((item) => item.id === job.id);
  if (!example || normalized.title !== example.title || normalized.place !== example.place) return normalized;
  const sample: Job = { ...normalized, cropGroup: normalized.cropGroup ?? example.cropGroup, experience: normalized.experience ?? example.experience, demoPosting: true };
  if (
    sample.extraDemoDatesAdded ||
    sample.dates.length !== example.dates.length ||
    !example.dates.every((date) => sample.dates.includes(date))
  ) {
    return sample;
  }

  return {
    ...sample,
    dates: [...sample.dates, "2026-11-28", "2026-11-30"].sort(),
    extraDemoDatesAdded: true,
  };
}

function updateDemoWorkPlace(work: Work): Work {
  return { ...work, job: updateDemoJobPlace(work.job) };
}

const initialWork: Work[] = [
  {
    id: "AS-101",
    job: seed[0],
    date: "2026-11-23",
    worker: "김하루",
    status: "근무 확정",
  },
  {
    id: "AS-102",
    job: seed[0],
    date: "2026-11-25",
    worker: "김하루",
    status: "지원 중",
  },
  {
    id: "AS-103",
    job: seed[0],
    date: "2026-11-23",
    worker: "박민수",
    status: "지원 중",
  },
];
const demoCancellations: Work[] = [
  {
    id: "AS-DEMO-WEATHER",
    job: seed[0],
    date: "2026-11-23",
    worker: "김하루",
    status: "근무 취소",
    category: "기상",
    reason: "호우와 돌풍으로 작업 시작 전에 확정 근무를 취소했어요.",
    at: "2026-11-23T07:10",
    demo: true,
  },
  {
    id: "AS-DEMO-FARM",
    job: seed[1],
    date: "2026-11-22",
    worker: "김하루",
    status: "근무 취소",
    category: "농장 사정",
    reason: "농장 장비 정비로 작업 시작 전에 확정 근무를 취소했어요.",
    at: "2026-11-22T07:20",
    demo: true,
  },
];
function useSaved<T>(key: string, initial: T, normalize?: (value: T) => T) {
  const [value, setValue] = useState<T>(() => {
    try {
      const saved = JSON.parse(localStorage.getItem(key) || "null") as T | null;
      if (saved === null) return initial;
      return normalize ? normalize(saved) : saved;
    } catch {
      return initial;
    }
  });
  function save(next: T) {
    setValue(next);
    localStorage.setItem(key, JSON.stringify(next));
  }
  return [value, save] as const;
}
const farmJobsStorage = "onday-jobs-v4";
function initialFarmJobs() {
  for (const key of [farmJobsStorage, "onday-jobs-v3", "onday-jobs-v2"]) {
    try {
      const saved = JSON.parse(localStorage.getItem(key) || "null") as Job[] | null;
      if (Array.isArray(saved)) {
        const normalized = saved.map(withAvailableDemoDates).map(normalizeRegionalDemoJob);
        return key === farmJobsStorage ? normalized : addRegionalDemoJobs(normalized, key === "onday-jobs-v2");
      }
    } catch {
      // Try the previous format if this cache is unreadable.
    }
  }
  return addRegionalDemoJobs(seed.map(withAvailableDemoDates));
}
function useFarmJobs() {
  const [jobs, setJobs] = useState(initialFarmJobs);
  function saveJobs(next: Job[]) {
    setJobs(next);
    localStorage.setItem(farmJobsStorage, JSON.stringify(next));
  }
  return [jobs, saveJobs] as const;
}
const money = (n: number) => n.toLocaleString("ko-KR") + "원";
const day = (d: string) =>
  new Date(d + "T12:00:00+09:00").toLocaleDateString("ko-KR", {
    month: "long",
    day: "numeric",
    weekday: "short",
    timeZone: "Asia/Seoul",
  });
function Mark({ purple = false }: { purple?: boolean }) {
  return (
    <span className={purple ? "mark insurance-mark" : "mark"} aria-hidden="true">
      {purple ? <img className="woori-symbol" src={wooriSymbol} alt="" /> : "✦"}
    </span>
  );
}
function Card({ children, tone = "" }: { children: ReactNode; tone?: string }) {
  return <section className={"card " + tone}>{children}</section>;
}
function Badge({ children }: { children: ReactNode }) {
  return <span className="badge">{children}</span>;
}
function App() {
  const [autoDemoOpen, setAutoDemoOpen] = useState(false);
  const closeAutoDemo = useCallback(() => setAutoDemoOpen(false), []);
  const [app, setApp] = useState("home");
  const [bankingHoneyEntry,setBankingHoneyEntry]=useState(false);
  const [tab, setTab] = useState("홈");
  const farmAuth = useFarmAuth();
  const [farmRoleChoice, setRole] = useState("근로자");
  const [farmSignupLoginId, setFarmSignupLoginId] = useState("");
  const farmMember = farmAuth.member;
  const farmMemberId = farmMember ? String(farmMember.id) : "";
  const role = farmMember ? (farmMember.role === "EMPLOYER" ? "고용주" : "근로자") : farmRoleChoice;
  const farmLogin = farmAuth.status === "authenticated" && farmMember !== null;
  const farmResumeActions = useFarmResume(farmLogin && farmMember?.role === "WORKER" && !farmAuth.operation ? farmMember.id : null, app === "farm" && tab === "마이페이지");
  const farmConfirmation = useFarmConditionConfirmation(farmLogin && farmMember?.role === "WORKER" && !farmAuth.operation ? farmMember.id : null);
  const farmChangeReason = useFarmChangeReason(farmLogin && farmMember && !farmAuth.operation ? farmMember.id : null, farmLogin && farmMember && !farmAuth.operation ? farmMember.role : null);
  const farmSelection = useFarmSelection(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmRecruitmentClose = useFarmRecruitmentClose(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmEarlyEnd = useFarmEarlyEnd(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmScheduleUpdate = useFarmScheduleUpdate(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmWorkGroupUpdate = useFarmWorkGroupUpdate(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmScheduleCancellation = useFarmScheduleCancellation(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmPostingRegion = useFarmPostingRegion(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmWorkCompletion = useFarmWorkCompletion(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmWorkCancellation = useFarmWorkCancellation(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);
  const farmWorkCancelAll = useFarmWorkCancelAll(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null);

  const restoreCancelAllSession = farmWorkCancelAll.restoreVerifiedSession;
  const restoreScheduleSession = farmScheduleUpdate.restoreVerifiedSession;
  const restoreWorkGroupSession = farmWorkGroupUpdate.restoreVerifiedSession;
  const farmWithdrawal = useFarmApplicationWithdrawal(farmLogin && farmMember?.role === "WORKER" && !farmAuth.operation ? farmMember.id : null);
  const restoreWithdrawalSession = farmWithdrawal.restoreVerifiedSession;
  useEffect(() => {
    if (farmMember?.role === "WORKER" && !farmAuth.operation) restoreWithdrawalSession(farmMember);
  }, [farmMember, farmAuth.operation, restoreWithdrawalSession]);
  const restoreCompletionSession = farmWorkCompletion.restoreVerifiedSession;
  const restoreScheduleCancellationSession = farmScheduleCancellation.restoreVerifiedSession;
  const restorePostingRegion = farmPostingRegion.restoreVerifiedSession;
  // 인증 훅이 /me·로그인으로 새로 검증한 회원만 전달한다. 쓰기 오류만으로는 실행하지 않는다.
  useEffect(() => {
    if (farmMember?.role === "EMPLOYER" && !farmAuth.operation) {
      restoreCancelAllSession(farmMember);
      restoreScheduleSession(farmMember);
      restoreWorkGroupSession(farmMember);
      restoreCompletionSession(farmMember);
      restoreScheduleCancellationSession(farmMember);
      restorePostingRegion(farmMember);
    }
  }, [farmMember, farmAuth.operation, restoreCancelAllSession, restoreScheduleSession, restoreWorkGroupSession, restoreCompletionSession, restoreScheduleCancellationSession, restorePostingRegion]);
  const insuranceAuth = useInsuranceAuth(handleInsuranceAuthenticated);
  const [insuranceSignupLoginId,setInsuranceSignupLoginId]=useState("");
  const insLogin = insuranceAuth.status === "authenticated" && insuranceAuth.member?.role === "WORKER";
  const insuranceContext = useRef(app);
  useEffect(() => { insuranceContext.current = app; }, [app]);
  const [largeText, setLargeText] = useSaved("wonday-large-text-v2", false);
  const [weatherRegion, setWeatherRegion] = useSaved<GyeonggiRegion>("wonday-weather-region", defaultWeatherRegion);
  const insuranceName = insuranceAuth.member?.name ?? "";
  const [platformLink, setPlatformLink] = useState<{ memberId: number; status: PlatformLinkStatus } | null>(null);
  const [platformLinkRevision, setPlatformLinkRevision] = useState(0);
  // 연동은 보험 서버 응답과 현재 세션 회원이 일치하고 최신 동의까지 확인된 경우만 인정한다.
  const linked = insLogin && platformLink?.memberId === insuranceAuth.member?.id &&
    platformLink?.status.linked === true && !platformLink.status.consentRequired;
  const [jobs, setJobs] = useFarmJobs();
  const jobCreation = useFarmJobCreation(farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null, app === "farm" && tab === "공고 등록");
  const [serverSearch, setServerSearch] = useState<{ memberId: string; value: FarmServerSearch } | null>(null);
  const [farmBrowseMode, setFarmBrowseMode] = useState<FarmBrowseMode>("일자리 상세검색");
  const [mapRegion, setMapRegion] = useState<{ memberId: string; code: string } | null>(null);
  const selectedMapRegion = mapRegion?.memberId === farmMemberId ? mapRegion.code : "41";
  const appliedServerSearch = serverSearch?.memberId === farmMemberId ? serverSearch.value : emptyServerSearch;
  const effectiveServerSearch = tab === "일자리"
    ? farmBrowseMode === "지역별 일자리" ? { ...emptyServerSearch, regions: [selectedMapRegion] } : appliedServerSearch
    : emptyServerSearch;
  const farmPostingQuery = useFarmPostingList(app === "farm" && farmLogin && farmMember?.role === "WORKER" && !farmAuth.operation ? farmMember.id : null, effectiveServerSearch);
  const [works, setWorks] = useSaved("onday-works-v2", initialWork, (saved) => saved.map(updateDemoWorkPlace));
  // 납입 시연용 자료다. 실제 계약·보상 목록과 홈 건수는 보험 API만 사용한다.
  const [policies, setPolicies] = useSaved<Policy[]>("onday-policies-v2", []);
  const [sampleContracts, setSampleContracts] = useSaved("wonday-premium-samples", samplePolicies);
  const usingSamples = policies.length === 0;
  const displayedPolicies = usingSamples ? sampleContracts : policies;
  const [managementFarmId, setManagementFarmId] = useState("");
  const [detail, setDetail] = useState<Job | null>(null);
  const [notificationTarget,setNotificationTarget]=useState<{memberId:number;role:"WORKER"|"EMPLOYER";item:NotificationItem}|null>(null);
  const [homePostingIds,setHomePostingIds]=useState<number[]>([]);
  const receiveHomePostingIds=useCallback((ids:number[])=>setHomePostingIds(old=>JSON.stringify(old)===JSON.stringify(ids)?old:ids),[]);
  const employerPostingQuery = useFarmEmployerJobs(app === "farm" && farmLogin && farmMember?.role === "EMPLOYER" && !farmAuth.operation ? farmMember.id : null,
    JSON.stringify([app, tab, detail?.id ?? null]));
  const [work, setWork] = useState<Work | null>(null);
  const [cancellationTarget, setCancellationTarget] = useState<Work | null>(null);
  const [selected, setSelected] = useState<string[]>([]);
  const [closed, setClosed] = useSaved<string[]>("onday-closed-v2", []);
  const [serverClaimId, setServerClaimId] = useState<number>();
  const [claimView, setClaimView] = useState<"guide" | "history" | "login">("guide");
  const [claimCategory, setClaimCategory] = useState<ClaimCategory>("기후");
  const [premiumIndex, setPremiumIndex] = useState(0);
  const [registerSalaryAccount, setRegisterSalaryAccount] = useState(false);
  const consumeSalaryAccountRegistration = useCallback(() => setRegisterSalaryAccount(false), []);
  const [availableHoneyMoney, setAvailableHoneyMoney] = useState(12000);
  const [baseModal, setBaseModal] = useState("");
  const farmNotificationActions=useFarmNotifications(farmMember?.id??0,farmMember?.role??"WORKER",app==="farm"&&farmLogin&&!farmAuth.operation&&(baseModal==="알림"||farmMember?.role==="EMPLOYER"&&tab==="이력서 알림"&&!notificationTarget&&!detail&&!work));
  const farmInsuranceGuide = useFarmInsuranceGuide(
    app === "farm" && farmLogin && farmMember?.role === "WORKER" && !farmAuth.operation ? farmMember.id : null,
    JSON.stringify([app, tab, detail?.id ?? null, work?.id ?? null, baseModal, farmAuth.operation]));
  const dismissFarmInsuranceGuide = farmInsuranceGuide.dismiss;
  const setModal = useCallback((value: string) => {
    dismissFarmInsuranceGuide();
    setBaseModal(value);
  }, [dismissFarmInsuranceGuide]);
  const modal = baseModal || (farmInsuranceGuide.showGuide ? "지원 완료" : "");
  const [insuranceHandoffEnglish, setInsuranceHandoffEnglish] = useState(false);
  const [toast, setToast] = useState("");
  const [filter, setFilter] = useState("전체");
  const [farmFilters, setFarmFilters] = useState<FarmFilters>(emptyFarmFilters);
  const [farmSearchFilters, setFarmSearchFilters] = useState<FarmSearchFilters>(emptyFarmSearchFilters);
  const [farmProfilePage, setFarmProfilePage] = useState<FarmProfilePage>("지원한 일자리");
  const preferencesMemberId=app==="farm"&&farmLogin&&farmMember?.role==="WORKER"&&!farmAuth.operation?farmMember.id:null;
  const myPreferencesRequested=tab==="마이페이지"&&["맞춤 설정","맞춤 일자리"].includes(farmProfilePage);
  const [myPreferencesOwner,setMyPreferencesOwner]=useState<number|null>(null);
  if(myPreferencesOwner!==null&&(tab!=="마이페이지"||myPreferencesOwner!==preferencesMemberId))setMyPreferencesOwner(null);
  else if(myPreferencesRequested&&preferencesMemberId!==null&&myPreferencesOwner!==preferencesMemberId)setMyPreferencesOwner(preferencesMemberId);
  // MY 안에서 다른 카드로 이동해도 전송 중인 저장 결과는 수신한다.
  const preferencesEnabled=preferencesMemberId!==null&&(myPreferencesRequested||tab==="마이페이지"&&myPreferencesOwner===preferencesMemberId||tab==="일자리"&&farmBrowseMode==="맞춤 일자리");
  const farmPreferenceActions=useFarmPreferences(preferencesMemberId,preferencesEnabled);
  const preferencesView=farmPreferenceActions.state.current;
  const matchedWanted=preferencesMemberId!==null&&(tab==="마이페이지"&&farmProfilePage==="맞춤 일자리"||tab==="일자리"&&farmBrowseMode==="맞춤 일자리");
  const matchedQuery=useFarmPostingList(matchedWanted&&farmPreferenceActions.ready&&!farmPreferenceActions.state.loading&&!farmPreferenceActions.state.readError&&preferencesView&&hasPreferences(preferencesView)?preferencesMemberId:null,preferencesSearch(preferencesView??emptyPreferences));
  const [applicationListVisit, setApplicationListVisit] = useState(0);
  const applicationCountQuery = useFarmApplicationCount(
    app === "farm" && farmLogin && farmMember?.role === "WORKER" && !farmAuth.operation && !detail && !work && ["홈", "마이페이지"].includes(tab) ? farmMember.id : null,
    JSON.stringify([app, tab, applicationListVisit]));
  const [farmPreferences, setFarmPreferences] = useSaved<FarmFilters>("onday-farm-preferences", emptyFarmFilters, normalizeFarmFilters);

  const [step, setStep] = useState(-1);
  const [enrollmentComplete, setEnrollmentComplete] = useState(false);
  const [createdContract, setCreatedContract] = useState<{ memberId: number; contract: InsuranceContract } | null>(null);
  const [product, setProduct] = useState("든든한 하루");
  const [productId, setProductId] = useState<number | null>(null);
  const farmLoginContext = useRef({ app });
  useEffect(() => { farmLoginContext.current = { app }; }, [app]);
  const [pendingJoin, setPendingJoin] = useState(false);
  const insuranceScreenVersion = useRef(0);
  // 같은 MY로 돌아온 경우도 이전 화면과 구분해 늦은 요청이 새 입력창을 건드리지 않게 한다.
  useEffect(() => { insuranceScreenVersion.current += 1; }, [app, tab, step, claimView, modal]);
  const isEnrolling = app === "insurance" && step >= 0;
  const isClaimGuide = app === "insurance" && tab === "보험금 청구" && claimView === "guide";
  const isAuthScreen = (app === "farm" && !farmLogin) || modal === "보험 회원가입" ||
    (app === "insurance" && !insLogin && (isEnrolling || ["MY", "보험료 납입"].includes(tab) ||
      (tab === "보험금 청구" && !isClaimGuide)));
  const claimLocation = app === "insurance" && insLogin && !isEnrolling
    ? tab === "홈" ? "home" : tab === "보험금 청구" && claimView === "history" ? "history" : null : null;
  const [insuranceLaunching, setInsuranceLaunching] = useState(false);
  const [platformLaunching, setPlatformLaunching] = useState(false);
  const platformLaunchTimer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const insuranceLaunchTimer = useRef<number | undefined>(undefined);
  const toastTimer = useRef<number | undefined>(undefined);
  const farmDatesRef = useRef<HTMLElement>(null);
  const screenRef = useRef<HTMLDivElement>(null);
  const [lastEmployerPosting,setLastEmployerPosting]=useState<{memberId:number;postingId:number}|null>(null);
  useFarmScrollMemory(`${app}:${farmMember?.id??"guest"}:${farmMember?.role??"guest"}`,JSON.stringify([tab,detail?.id,work?.id]));
  const [tabScrollRequest, setTabScrollRequest] = useState(0);
  useEffect(() => {
    if (tabScrollRequest) screenRef.current?.scrollTo({ top: 0, left: 0, behavior: "instant" });
  }, [tabScrollRequest]);
  const farmScreenHistory = useRef<FarmScreenState[]>([]);
  const farmProfileReturnToSource = useRef(false);
  const insuranceScreenHistory = useRef<string[]>([]);
  const expireInsuranceSession = insuranceAuth.expireSession;
  const handleInsuranceSessionExpired = useCallback(() => {
    expireInsuranceSession();
    setPlatformLink(null);
    setCreatedContract(null);
    setEnrollmentComplete(false);
    setPendingJoin(false);
    // 취소된 이전 화면의 요청 때문에 다른 앱을 강제로 이동시키지 않는다.
    if (insuranceContext.current !== "insurance") return;
    setModal("");
    setStep(-1);
    // 청구 내역은 재로그인 후 같은 목록으로 복귀한다. 공개 화면·가입 단계에서는 MY 로그인을 연다.
    if (tab !== "보험금 청구" || claimView !== "history" || isEnrolling) {
      setClaimView("guide");
      setTab("MY");
    }
    setTabScrollRequest(value => value + 1);
  }, [expireInsuranceSession, setModal, tab, claimView, isEnrolling,
    setPlatformLink, setCreatedContract, setEnrollmentComplete, setPendingJoin,
    setStep, setClaimView, setTab, setTabScrollRequest]);
  const claimQuery = useInsuranceClaims(insuranceAuth.member?.id ?? null, claimLocation, handleInsuranceSessionExpired);
  useEffect(() => () => {
    window.clearTimeout(toastTimer.current);
    window.clearTimeout(insuranceLaunchTimer.current);
    window.clearTimeout(platformLaunchTimer.current);
  }, []);
  function openSalaryAccountRegistration() {
                    if (platformLaunching) return;
                    setModal("");
                    setPlatformLaunching(true);
                    platformLaunchTimer.current = window.setTimeout(() => {
                      setApp("farm");
                      setRole("근로자");
                      nav("마이페이지");
                      setRegisterSalaryAccount(true);
                      setPlatformLaunching(false);
                    }, 1400);

  }
  function launchInsurance() {
    if (insuranceLaunching) return;
    setModal("");
    setInsuranceLaunching(true);
    insuranceLaunchTimer.current = window.setTimeout(() => {
      open("insurance");
      setInsuranceLaunching(false);
    }, 1000);
  }
  function startEnrollment() {
    setEnrollmentComplete(false);
    setPendingJoin(false);
    setTab("상품");
    setStep(0);
  }
  function notify(s: string) {
    window.clearTimeout(toastTimer.current);
    setToast(s);
    toastTimer.current = window.setTimeout(() => setToast(""), 2600);
  }
  function nav(t: string, rememberFarmScreen = true) {
    farmProfileReturnToSource.current = false;
    setNotificationTarget(null);
    if (app === "insurance" && rememberFarmScreen && t !== tab) {
      insuranceScreenHistory.current.push(tab);
      if (insuranceScreenHistory.current.length > 40) insuranceScreenHistory.current.shift();
    }
    if (rememberFarmScreen && app === "farm" && farmLogin &&
      ["홈", "일자리", "내 공고", "공고 등록", "이력서 알림", "내 근무", "마이페이지"].includes(t) &&
      (t !== tab || detail || work)) {
      farmScreenHistory.current.push({ tab, detailId: detail?.id ?? null, workId: work?.id ?? null, selected,
        mode: farmBrowseMode, filters: farmFilters, searchFilters: farmSearchFilters, profilePage: farmProfilePage, statusFilter: filter });
      if (farmScreenHistory.current.length > 40) farmScreenHistory.current.shift();
    }
    setEnrollmentComplete(false);
    setPendingJoin(false);
    setTab(t);
    if (t === "내 근무") setApplicationListVisit(value => value + 1);
    setDetail(null);
    setWork(null);
    setStep(-1);
    setFilter("전체");
    setFarmBrowseMode("일자리 상세검색");
    setFarmFilters(emptyFarmFilters);
    setFarmSearchFilters(emptyFarmSearchFilters);
    setFarmProfilePage("지원한 일자리");
    setClaimView("guide");
    setClaimCategory("기후");
  }
  function goInsuranceBack() {
    if (tab === "보험금 청구" && claimView !== "guide") { setClaimView("guide"); return; }
    nav(insuranceScreenHistory.current.pop() ?? "홈", false);
  }
  function openClaimHistory(status = "전체") {
    nav("보험금 청구");
    setClaimView("history");
    setFilter(status);
  }
  function showClaimForm() {
    if (!insLogin) {
      setClaimView("login");
      return;
    }
    setModal("수동 접수");
  }
  function resumeInsuranceAction() {
    if (pendingJoin) startEnrollment();
    else if (tab === "보험금 청구" && claimView === "login") {
      setClaimView("guide");
      setModal("수동 접수");
    }
  }
  function advanceEnrollment() {
    if (step === 1 && linked) setStep(2);
  }

  function payPremium(index: number, paymentMethod: PaymentMethod, honeyMoney = 0) {
    const policy = displayedPolicies[index];
    if (!policy) return;
    const installments = policy.installments ?? initialInstallment;
    if (installments.paidInstallments >= installments.totalInstallments) return;
    if (paymentMethod === "꿀머니" && (!Number.isInteger(honeyMoney) || honeyMoney <= 0 || honeyMoney > Math.min(availableHoneyMoney, installments.monthlyPremium))) return;

    const updated = displayedPolicies.map((item, itemIndex) =>
      itemIndex === index
        ? { ...item, paymentMethod, installments: { ...installments, paidInstallments: installments.paidInstallments + 1 } }
        : item,
    );
    if (usingSamples) setSampleContracts(updated);
    else setPolicies(updated);
    if (paymentMethod === "꿀머니") setAvailableHoneyMoney((balance) => balance - honeyMoney);
    setModal("");
    notify(paymentMethod + " 모의 납입을 완료했어요.");
  }

  function open(a: string) {
    if(a!=="banking")setBankingHoneyEntry(false);
    farmScreenHistory.current = [];
    insuranceScreenHistory.current = [];
    setModal("");
    setApp(a);
    nav("홈", false);
  }
  const myApplications = works.filter((w) => w.worker === "김하루");
  const mine = [...myApplications, ...demoCancellations];
  const isEmployer = role === "고용주";
  const guideTitle = modal || (app === "farm"
    ? !farmLogin ? tab === "회원가입" ? "회원가입" : "플랫폼 로그인"
      : work ? "근무 상세"
      : detail ? "공고 상세"
      : tab === "일자리" ? farmBrowseMode
      : tab === "마이페이지" && !isEmployer ? farmProfilePage
      : tab === "홈" ? "농작업 일자리" : tab
    : isEnrolling ? enrollmentSteps[step].title
      : enrollmentComplete && tab === "MY" ? "보험 가입 완료"
      : !insLogin && (["MY", "보험료 납입"].includes(tab) || (tab === "보험금 청구" && !isClaimGuide)) ? "보험 로그인"
      : tab === "보험금 청구" && claimView === "history" ? "청구 내역"
      : tab === "홈" ? "보험 홈" : tab);
  const guideDescription = modal ? dialogDescriptions[modal] ?? "상세 내용을 확인하세요."
    : app === "farm"
      ? !farmLogin ? tab === "회원가입" ? "내국인·외국인을 구분해 가입하세요. 등록번호는 입력 형식만 확인하며, 실제 본인인증은 제공되지 않아요." : "근로자 또는 고용주를 선택하고 로그인하세요."
        : work ? "근무 일정과 작업 장소, 진행 상태를 확인하세요."
        : detail ? isEmployer ? "공고의 근무 일정과 지원자를 확인하세요." : "일급과 작업 조건, 날짜별 모집 상태를 확인하세요."
        : tab === "홈" ? isEmployer ? "공고를 등록하고 모집 현황을 확인하세요." : "모집 중인 일자리를 조회하고 공고 상세에서 날짜별 근무 조건을 확인하세요."
        : farmScreenDescriptions[guideTitle] ?? "계정과 서비스 설정을 확인하세요."
      : isEnrolling ? step <= 1 ? "보험 서버에서 동의와 농업 근로자 정보를 확인해 계정을 연결하세요." : "상품 약관과 본인정보를 확인하고 보험 가입을 신청하세요."
        : guideTitle === "보험 가입 완료" ? "가입을 마쳤어요. MY에서 계약 내용을 확인할 수 있어요."
        : guideTitle === "보험 로그인" ? "로그인하면 계약 조회, 보험료 납입, 청구를 이용할 수 있어요."
        : insuranceScreenDescriptions[tab === "홈" ? tab : guideTitle] ?? "현재 화면에서 보험 서비스 정보를 확인하세요.";
  const employerId = farmMemberId;
  const ownedJobs = employerPostingQuery.data?.jobPostings.map(posting => ({...employerPostingCard(posting, employerId),recentlyViewed:lastEmployerPosting?.memberId===farmMember?.id&&lastEmployerPosting?.postingId===posting.jobPostingId})) ?? [];
  const listedJobs = isEmployer ? ownedJobs : farmPostingQuery.items.map(item => ({ ...postingCard(item),
    matchingDates: !!(effectiveServerSearch.dates.length || effectiveServerSearch.startTime || effectiveServerSearch.endTime) }));
  const farmFavoriteActions = useFarmFavorites(app === "farm" && farmLogin && farmMember?.role === "WORKER" && !farmAuth.operation ? farmMember.id : null,
    [...listedJobs.map(job => job.id), ...matchedQuery.items.map(job=>job.jobPostingId), ...homePostingIds, ...(detail?.serverPosting ? [detail.id] : [])],
    tab === "마이페이지" && !detail && !work && farmProfilePage === "찜한 일자리", JSON.stringify([app, tab, detail?.id, work?.id, farmProfilePage]));
  const farmFavorites = Object.values(farmFavoriteActions.states).filter(state => state.favorite).map(state => state.jobPostingId);
  const favoriteCount = farmFavoriteActions.count ?? "—";
  const farmJobListTab = isEmployer ? "내 공고" : "일자리";
  const canApply = app === "farm" && farmLogin && !isEmployer && !!detail && !detail.serverPosting && !work;

  function openFarmList(mode: FarmBrowseMode = "일자리 상세검색", filters = emptyFarmFilters) {
    nav(farmJobListTab);
    setFarmBrowseMode(mode);
    setFarmFilters(filters);
    setFarmSearchFilters(normalizeFarmSearchFilters(filters));
  }

  function openFarmProfile(page: FarmProfilePage = "지원한 일자리") {
    if (page === "지원한 일자리") { nav("내 근무"); return; }
    const fromAnotherTab = tab !== "마이페이지";
    nav("마이페이지");
    farmProfileReturnToSource.current = fromAnotherTab;
    setFarmProfilePage(page);
  }

  function goFarmBack() {
    const backEvent=new Event("farm:back",{cancelable:true});
    window.dispatchEvent(backEvent);
    if(backEvent.defaultPrevented)return;
    if (!farmLogin && tab === "회원가입") return nav("홈");
    if (!farmLogin) return open("home");
    if (work) return setWork(null);
    if (detail) { setDetail(null); setSelected([]); return; }
    if (tab === "마이페이지" && !farmProfileReturnToSource.current && ["맞춤 설정", "이력서·경력", "급여 수령 계좌"].includes(farmProfilePage)) {
      setFarmProfilePage("지원한 일자리");
      return;
    }
    restoreFarmScreen();
  }

  function closeFarmProfileEditor(menu: "resume" | "preferences") {
    const active=document.activeElement;
    const restoreFocus=active instanceof HTMLButtonElement&&!!active.closest(".farm-server-resume,.farm-server-preferences,.farm-header");
    const fromAnotherTab=farmProfileReturnToSource.current;
    if(fromAnotherTab)restoreFarmScreen();
    else setFarmProfilePage("지원한 일자리");
    requestAnimationFrame(()=>{
      if(!fromAnotherTab)screenRef.current?.scrollTo({top:0,behavior:"instant"});
      // 다른 곳으로 옮긴 초점은 빼앗지 않고, 숨겨진 편집기 대신 보이는 진입점으로 복원한다.
      if(!restoreFocus||document.visibilityState==="hidden"||(document.activeElement!==active&&document.activeElement!==document.body))return;
      const selector=fromAnotherTab?'[aria-label="서버 맞춤 일자리"] > button.secondary':`[data-profile-menu="${menu}"]`;
      screenRef.current?.querySelector<HTMLButtonElement>(selector)?.focus({preventScroll:true});
    });
  }

  function restoreFarmScreen() {
    farmProfileReturnToSource.current = false;
    const previous = farmScreenHistory.current.pop();
    if (!previous) {
      if (tab !== "홈") nav("홈", false);
      else open("home");
      return;
    }
    setTab(previous.tab);
    setDetail((isEmployer ? ownedJobs : listedJobs).find((job) => job.id === previous.detailId) ?? null);
    setWork(isEmployer ? null : mine.find((entry) => entry.id === previous.workId) ?? null);
    setSelected(previous.selected);
    setFarmBrowseMode(previous.mode);
    setFarmFilters(previous.filters);
    setFarmSearchFilters(previous.searchFilters);
    setFarmProfilePage(previous.profilePage);
    setFilter(previous.statusFilter);
  }

  function openFarmNotification(item:NotificationItem){
    if(!farmMember||farmAuth.operation)return;
    const memberId=farmMember.id,role=farmMember.role;
    setModal("");nav(role==="EMPLOYER"?"내 공고":"내 근무");setDetail(null);setWork(null);setNotificationTarget({memberId,role,item});
  }
  function openFarmJob(job: Job) {
    setNotificationTarget(null);
    if(isEmployer&&farmMember)setLastEmployerPosting({memberId:farmMember.id,postingId:job.id});
    setDetail(isEmployer ? job : { ...job, serverPosting: true });
    setSelected([]);
  }

  function confirmedWorkActions(entry: Work) {
    if (!isEmployer || entry.status !== "근무 확정") return null;
    return <div className="farm-confirmed-actions">
      <button type="button" onClick={() => { setWork(entry); setModal("근무 완료"); }}>근무 완료</button>
      <button type="button" onClick={() => { setWork(entry); setModal("근무 취소"); }}>근무 취소</button>
    </div>;
  }
  function countConfirmed(job: Job, date: string) {
    if (job.serverEmployerPosting) return employerPostingQuery.data?.jobPostings.find(x => x.jobPostingId === job.id)?.schedules.find(x => x.workDate === date)?.confirmedCount ?? 0;
    if (job.serverPosting) return farmPostingQuery.items.find(item => item.jobPostingId === job.id)?.recruitingSchedules.find(item => item.workDate === date)?.confirmedCount ?? 0;
    return works.filter((entry) => entry.job.id === job.id && entry.date === date &&
      entry.status === "근무 확정").length;
  }

  function isDayClosed(job: Job, date: string, filled: number) {
    return closed.includes(job.id + date) || filled >= job.count;
  }

  function availableFarmDates(job: Job) {
    if (job.serverEmployerPosting) return employerPostingQuery.data?.jobPostings.find(x => x.jobPostingId === job.id)?.schedules.filter(x => x.recruiting).map(x => x.workDate) ?? [];
    if (job.serverPosting) return job.dates;
    return job.dates.filter((date) => !isDayClosed(job, date, countConfirmed(job, date)));
  }

  function countOpenDays(job: Job) {
    return availableFarmDates(job).length;
  }

  const openFarmJobs = listedJobs.filter((job) => countOpenDays(job) > 0);

  const appliedJobCount = applicationCountQuery.count ?? "—";
  const matchedFarmJobs = isEmployer && hasFarmFilters(farmPreferences) ? searchFarmJobs(openFarmJobs, farmPreferences) : [];

  function toggleFarmFavorite(job: Job) {
    if (!farmMemberId || isEmployer || !job.serverPosting) return;
    const state = farmFavoriteActions.states[job.id];
    if (state) void farmFavoriteActions.toggle(job.id, !state.favorite);
  }

  function farmJobCard(job: Job) {
    return <FarmJobCard key={job.id} job={job} openDays={countOpenDays(job)} onOpen={() => openFarmJob(job)}
      favorite={farmFavorites.includes(job.id)} onFavoriteChange={isEmployer ? undefined : () => toggleFarmFavorite(job)} />;
  }

  function beginWorkerCancellation(entry: Work) {
    if (isEmployer || entry.worker !== "김하루") return;
    const blocked = workerCancellationBlockedReason(entry);
    if (blocked) return notify(blocked);
    setCancellationTarget(entry);
    setModal("취소 확인");
  }

  const detailDates = detail?.dates.map((date) => {
    const filled = countConfirmed(detail, date);
    const application = myApplications.find((entry) => entry.job.id === detail.id && entry.date === date &&
      !["지원 취소", "근무 취소"].includes(entry.status));
    return { date, filled, status: application?.status, closed: isDayClosed(detail, date, filled) };
  }) ?? [];
  const selectableDates = detailDates.filter((date) => !date.closed && !date.status);
  const unavailableDates = detailDates.filter((date) => date.closed || date.status);
  const selectedDates = selectableDates.filter(({ date }) => selected.includes(date));

  function applyToJob(job: Job) {
    if (job.serverPosting || !selectedDates.length) return;
    setWorks([
      ...works,
      ...selectedDates.map(({ date }) => ({
        id: "AS-" + crypto.randomUUID(),
        job: { ...job },
        date,
        worker: "김하루",
        status: "지원 중",
      })),
    ]);
    setToast("");
    setSelected([]);
    setModal("지원 완료");
  }
  const tabs =
    app === "farm"
      ? role === "고용주"
        ? ["내 공고", "공고 등록", "홈", "이력서 알림", "MY"]
        : ["일자리", "WONDAY", "홈", "내 근무", "MY"]
      : ["상품", "보험금 청구", "홈", "보험료 납입", "MY"];
  const insuranceTabIcons = ["products", "claim", "home", "payment", "profile"] as const;
  const farmTabIcons = isEmployer ? ["products", "plus", "home", "bell", "profile"] as const
    : ["products", "grid", "home", "calendar", "profile"] as const;
  const isTabActive = (label: string) => app === "farm" && label === "일자리" ? tab === "일자리"
    : app === "farm" && label === "MY" ? tab === "마이페이지" : tab === label;
  function handleFarmLoginSuccess() {
    const context = farmLoginContext.current;
    // 늦게 끝난 농업 로그인으로 사용자가 이동한 다른 앱 화면을 바꾸지 않는다.
    if (context.app !== "farm") return;
    nav("홈");
    notify("로그인했어요.");
  }

  async function handleFarmLogout() {
    if (await farmAuth.logout()) {
      if (farmLoginContext.current.app === "farm") {
        nav("홈");
        notify("로그아웃했어요.");
      }
    }
  }

  function handleInsuranceAuthenticated(member: InsuranceSessionMember) {
    setPlatformLink(null);
    setCreatedContract(null);
    setEnrollmentComplete(false);
    // nav/open이 취소한 동작이나 다른 앱·입력창은 늦은 인증 응답으로 재개하지 않는다.
    if (member.role !== "WORKER" || insuranceContext.current !== "insurance" ||
      modal && modal !== "보험 회원가입") return;
    if (modal === "보험 회원가입") setModal("");
    resumeInsuranceAction();
  }
  function handleInsuranceLoginSuccess() {
    if (insuranceContext.current !== "insurance") return;
    setModal("");
    setMyAction(null);
    insuranceScreenHistory.current = [];
    nav("홈", false);
    setTabScrollRequest(previous => previous + 1);
    notify("로그인했어요.");
  }
  async function handleInsuranceLogout() {
    const version = insuranceScreenVersion.current;
    if (!await insuranceAuth.logout()) return;
    setPlatformLink(null);
    setCreatedContract(null);
    // 인증 훅은 서버 결과를 반영하되, 후처리는 요청을 시작한 화면에 머문 경우에만 한다.
    if (insuranceContext.current !== "insurance" || insuranceScreenVersion.current !== version) return;
    setModal("");
    setStep(-1);
    setPendingJoin(false);
    notify("로그아웃했어요.");
  }
  function handleInsuranceSignupSuccess() {
    if (insuranceContext.current !== "insurance") return;
    setModal("");
    nav("홈");
    notify("회원가입을 완료했어요.");
  }
  function loginForm(insurance = false) {
    if (!insurance) return <FarmLogin auth={farmAuth} role={role} onRoleChange={setRole} initialLoginId={farmSignupLoginId}
      onSuccess={handleFarmLoginSuccess} onSignup={() => nav("회원가입")} />;
    return <InsuranceLogin key={insuranceSignupLoginId} initialLoginId={insuranceSignupLoginId} auth={insuranceAuth} onSignup={() => setModal("보험 회원가입")} onSuccess={handleInsuranceLoginSuccess} />;
  }
  function handlePlatformLinkStatus(status: PlatformLinkStatus | null) {
    const member = insuranceAuth.member;
    setPlatformLink(status && member ? { memberId: member.id, status } : null);
  }
  function handlePlatformSessionCheck() {
    setPlatformLink(null);
    void insuranceAuth.refresh();
  }
  const [myAction, setMyAction] = useState<"account" | "platform" | "salary" | null>(null);
  useEffect(() => {
    if (app !== "insurance" || tab !== "MY" || !myAction) return;
    const screen = screenRef.current;
    const panel = screen?.querySelector<HTMLElement>(`#my-${myAction}-panel`);
    if (!screen || !panel) return;
    let frame = 0;
    const alignPanel = () => {
      const startsAtTop = myAction === "account" || myAction === "platform";
      if (startsAtTop) panel.style.minHeight = `${Math.max(0, screen.clientHeight - 28)}px`;
      const top = panel.getBoundingClientRect().top - screen.getBoundingClientRect().top + screen.scrollTop;
      const height = panel.getBoundingClientRect().height;
      const target = !startsAtTop && height <= screen.clientHeight - 28
        ? top + height - screen.clientHeight + 14
        : top - 14;
      const reducedMotion = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
      screen.scrollTo({ top: Math.max(0, target), behavior: reducedMotion ? "instant" : "smooth" });
      panel.setAttribute("tabindex", "-1");
      panel.focus({ preventScroll: true });
    };
    const scheduleAlignment = () => {
      window.cancelAnimationFrame(frame);
      frame = window.requestAnimationFrame(alignPanel);
    };
    scheduleAlignment();
    const observer = typeof ResizeObserver !== "undefined" ? new ResizeObserver(scheduleAlignment) : null;
    observer?.observe(panel);
    return () => {
      window.cancelAnimationFrame(frame);
      observer?.disconnect();
      panel.style.minHeight = "";
    };
  }, [app, tab, myAction]);
  const platformLinkTrigger = useRef<HTMLButtonElement>(null);
  function handleRewardLinkRefresh() {
    setPlatformLink(null);
    setPlatformLinkRevision(value => value + 1);
    const trigger = platformLinkTrigger.current;
    if (!trigger) return;
    const reducedMotion = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
    trigger.scrollIntoView?.({ behavior: reducedMotion ? "instant" : "smooth", block: "center" });
    trigger.focus({ preventScroll: true });
    trigger.getAnimations?.().forEach(animation => animation.cancel());
    if (!reducedMotion) trigger.animate?.([
      { boxShadow: "0 0 0 0 rgba(0, 103, 170, 0)", filter: "brightness(1)" },
      { boxShadow: "0 0 0 7px rgba(0, 103, 170, .2)", filter: "brightness(1.25)" },
      { boxShadow: "0 0 0 0 rgba(0, 103, 170, 0)", filter: "brightness(1)" },
    ], { duration: 1000, iterations: 3 });
  }
  function handlePlatformLinkComplete() {
    setStep(1);
    notify("농업 본인 확인과 연동을 완료했어요.");
  }
  function handleContractCreated(contract: InsuranceContract) {
    const member = insuranceAuth.member;
    if (insuranceContext.current !== "insurance" || !isEnrolling || !member || member.role !== "WORKER") return;
    setCreatedContract({ memberId: member.id, contract });
    nav("MY");
    setEnrollmentComplete(true);
    notify("보험 가입을 완료했어요.");
  }
  function browseEnrollmentProducts() { nav("상품"); }
  function confirmEnrollmentLink() { setStep(0); }
  const textSizeToggle = (
    <button className="text-size-toggle" aria-pressed={largeText}
      aria-label={largeText ? "작은 글씨로 전환" : "큰 글씨로 전환"}
      onClick={() => setLargeText(!largeText)}>{largeText ? "작은 글씨" : "큰 글씨"}</button>
  );
  useEffect(() => {
    if (!document.documentElement.dataset.autoDemoFrame) return;
    const receive = (event: MessageEvent) => {
      if (event.origin !== location.origin || event.source !== window.parent || event.data?.type !== "wonday-demo-navigate") return;
      const destination = event.data.destination;
      if (destination === "farm") { open("farm"); nav("홈"); }
      if (destination === "insurance") { open("insurance"); nav("상품"); }
      if (destination === "premium") { open("insurance"); nav("보험료 납입"); }
      if (destination === "banking") { setBankingHoneyEntry(true); open("banking"); }
      if (destination === "work") { open("farm"); nav("내 근무"); }
      if (destination === "claims") { open("insurance"); openClaimHistory(); }
      if (destination === "claim-guide") { open("insurance"); nav("보험금 청구"); setClaimView("guide"); }
    };
    window.addEventListener("message", receive);
    document.documentElement.setAttribute("data-auto-demo-ready", "true");
    return () => { document.documentElement.removeAttribute("data-auto-demo-ready"); window.removeEventListener("message", receive); };
  });
  return (
    <FarmFavoriteContext.Provider value={farmFavoriteActions}><div className={app === "insurance" ? "studio insurance" : app === "farm" ? "studio farm-ui" : app === "banking" || app === "global" ? "studio banking-background" : "studio"}>
      {autoDemoOpen && <AutoDemo onClose={closeAutoDemo} />}
      <aside className="studio-side">
        <a
          className="wordmark"
          href="#"
          onClick={(e) => {
            e.preventDefault();
            open("home");
          }}
        >
          <img className="woori-sidebar-logo" src={wooriSymbol} alt="우리" /> <span className="woori-oneday-name">WON데이</span>
        </a>
        <div className="studio-copy">
          {(app !== "home" || modal) ? <div className="studio-screen-guide" role="status" aria-atomic="true">
            <div className="studio-title-group">
            <span className="overline">{app === "farm" ? agriworkName : app === "insurance" ? "WON데이 보험" : app === "banking" ? "우리WON뱅킹" : app === "global" ? "우리WON글로벌" : "홈 화면"}</span>
            <h1>{app === "banking" ? "우리WON뱅킹" : app === "global" ? "우리WON글로벌" : guideTitle}</h1>
            </div>
            <p>{app === "banking" ? "공식 앱의 계좌 카드와 금융 메뉴 구성을 참고한 체험 화면이에요. 계좌 조회와 이체 입력 흐름을 둘러보세요." : app === "global" ? "공식 앱의 언어 선택과 해외송금 중심 구성을 참고했어요. 주요 메뉴는 영어와 한국어로 전환할 수 있어요." : guideDescription}</p>
          </div> : <>
          <div className="studio-title-group">
          <span className="overline">홈 화면</span>
          <h1>
            좋은 일자리와
            <br />
            안심되는 하루.<span className="lime-dot">✳</span>
          </h1>
          </div>
          <p>
            일을 찾는 순간부터 하루를 마칠 때까지.
            <br />
            WON데이가 당신의 내일을 함께 준비해요.
          </p>
          </>}
          <div className="studio-links">
            <button className={app === "home" ? "active" : ""} onClick={() => open("home")}><FarmIcon name="grid" />홈 화면<span aria-hidden="true">↗</span></button>
            <button className={"studio-demo-launch" + (autoDemoOpen ? " active" : "")} aria-haspopup="dialog" onClick={() => setAutoDemoOpen(true)}><FarmIcon name="arrow" />자동 시연<span aria-hidden="true">▶</span></button>
            <button
              className={app === "farm" ? "active" : ""}
              onClick={() => open("farm")}
            >
              <img className="agriwork-shortcut-symbol" src={agriworkSymbol} width={34} height={34} alt="" />
              <strong className="agriwork-shortcut-name">{agriworkName}</strong><span aria-hidden="true">↗</span>
            </button>
            <button
              className={app === "insurance" ? "active" : ""}
              onClick={() => open("insurance")}
            >
              <img className="agriwork-shortcut-symbol" src={wooriSymbol} alt="" /> WON데이 보험 <span>↗</span>
            </button>
            <button className={app === "banking" ? "active" : ""} onClick={() => open("banking")}><img className="woori-sidebar-app-icon" src={wonBankingIcon} alt="" />우리WON뱅킹<span aria-hidden="true">↗</span></button>
            <button className={app === "global" ? "active" : ""} onClick={() => open("global")}><img className="woori-sidebar-app-icon" src={wonGlobalIcon} alt="" />우리WON글로벌<span aria-hidden="true">↗</span></button>
          </div>
        </div>
      </aside>
      <main className={"phone " + (app === "home" ? "launcher" : app === "banking" || app === "global" ? "won-phone" : isEnrolling ? "enrolling" : "") + (largeText ? app === "insurance" ? " insurance-large-text" : app === "farm" ? " farm-large-text" : "" : "")}>
        <BankTransactionNotification />
        <div className="status-bar" role="group" aria-label="기기 상태 미리보기">
          <b className="status-time">9:41</b>
          <span className="island" aria-hidden="true" />
          <span className="status-indicators" role="img" aria-label="신호 양호, Wi-Fi 연결, 배터리 80%">
            <svg className="status-signal" viewBox="0 0 20 14" fill="currentColor" aria-hidden="true">
              <rect x="0" y="9" width="3.5" height="5" rx=".8" />
              <rect x="5.5" y="6" width="3.5" height="8" rx=".8" />
              <rect x="11" y="3" width="3.5" height="11" rx=".8" />
              <rect x="16.5" width="3.5" height="14" rx=".8" />
            </svg>
            <svg className="status-wifi" viewBox="0 0 18 14" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true">
              <path d="M1.5 4a11.1 11.1 0 0 1 15 0M4.5 7.2a6.6 6.6 0 0 1 9 0M7.4 10.2a2.4 2.4 0 0 1 3.2 0" />
              <circle cx="9" cy="12.5" r=".8" fill="currentColor" stroke="none" />
            </svg>
            <svg className="status-battery" viewBox="0 0 28 14" fill="currentColor" aria-hidden="true">
              <rect x=".6" y="1" width="23.5" height="12" rx="3" fill="none" stroke="currentColor" strokeOpacity=".4" strokeWidth="1.2" />
              <rect x="2.5" y="3" width="16" height="8" rx="1.4" />
              <path d="M25.6 4.5c2.4.4 2.4 4.6 0 5Z" opacity=".5" />
            </svg>
          </span>
        </div>
        {app === "banking" || app === "global" ? <WooriBankingApp onOpenFarm={() => open("farm")} initialHoney={bankingHoneyEntry} onPayPremium={() => { setApp("insurance"); nav("보험료 납입"); }} onRegisterSalaryAccount={openSalaryAccountRegistration} key={app} global={app === "global"} onClose={() => open("home")} onInsurance={(english) => { setInsuranceHandoffEnglish(english); setModal("보험 앱으로 이동할까요?"); }} /> : app === "home" ? (
          <>
            <IphoneHomeWidgets onWeather={() => open("insurance")} onCalendar={() => { open("farm"); if (farmLogin) nav(role === "고용주" ? "내 공고" : "내 근무"); }} />
            <div className="home-apps">
              <button onClick={() => open("farm")}>
                <span className="app-icon farm-icon"><img src={agriworkSymbol} width={51} height={51} alt="" /></span>
                <b>{agriworkName}</b>
                <small>나에게 맞는 일자리</small>
              </button>
              <button onClick={() => open("insurance")}>
                <span className="app-icon insurance-icon" aria-hidden="true">
                  <img className="woori-symbol" src={wooriSymbol} alt="" />
                </span>
                <b>WONDAY 보험</b>
                <small className="insurer-wordmark">우리손해보험</small>
              </button>
              <button onClick={() => open("banking")}><span className="app-icon bank-app-icon"><img src={wonBankingIcon} alt="" /></span><b>우리WON뱅킹</b><small>나의 일상 금융</small></button>
              <button onClick={() => open("global")}><span className="app-icon bank-app-icon"><img src={wonGlobalIcon} alt="" /></span><b>우리WON글로벌</b><small>세계와 이어지는 금융</small></button>            </div>
            <div className="iphone-page-indicator" aria-hidden="true"><i /><i /></div>
            <IphoneDock />
          </>
        ) : (
          <>
            {app === "farm" && farmLogin && !work && (tab === "홈" || tab === "일자리" || tab === "내 공고" || tab === "마이페이지" || !!detail) &&
              <FarmScrollTop key={[tab, detail?.id, tab === "마이페이지" ? farmProfilePage : ""].join(":")} raised={canApply} threshold={tab === "마이페이지" ? 32 : 240} />}
            {isEnrolling ? (
              <header className="enrollment-header">
                <div className="enrollment-topline">
                  <button className="back" onClick={() => {
                    setStep(step - 1);
                  }}>← 이전</button>
                  <span>{product}</span>
                  {textSizeToggle}
                </div>
                <EnrollmentProgress step={step} compact />
                <div className="enrollment-auto">
                  <span>농업 계정 연동과 보험 가입은 실제로 저장됩니다.</span>
                </div>
              </header>
            ) : (
            <header className={`app-header${app === "insurance" && tab !== "홈" ? " insurance-header-with-back" : ""}`}>
              {app === "insurance" && tab !== "홈" && <button type="button" className="insurance-header-back" aria-label="뒤로 가기" onClick={goInsuranceBack}><FarmIcon name="chevronLeft" /><span>뒤로</span></button>}
              <button className="app-brand" onClick={() => nav("홈")}>
                {app === "farm" ? <img className="farm-wordmark" src={agriworkLogo} width={196} height={24} alt={agriworkName} /> :
                  <><Mark purple /><span className="insurer-wordmark">WON데이보험</span></>}
              </button>
              <div className={app === "insurance" ? "insurance-header-actions" : "farm-header-actions"}>
                {textSizeToggle}
                <button
                  className="icon-button"
                  aria-label="알림"
                  onClick={() => setModal("알림")}
                >
                  <InsuranceIcon name="bell" /><i />
                </button>
                {app !== "farm" && <button
                  className="icon-button"
                  aria-label="휴대폰 홈"
                  onClick={() => open("home")}
                >
                  <InsuranceIcon name="launcher" />
                </button>}
              </div>
              {app === "farm" && (farmLogin || tab === "회원가입") && (tab !== "홈" || !!detail || !!work) && <button type="button" className="farm-header-back" aria-label="뒤로 가기" onClick={goFarmBack}><FarmIcon name="chevronLeft" /><span>뒤로</span></button>}
              {app === "farm" && farmLogin && tab === "마이페이지" && !detail && !work && <h2 className="farm-header-page-title" id="farm-profile-title">마이페이지</h2>}
            </header>
            )}
            <div
              ref={screenRef}
              tabIndex={app === "farm" ? -1 : undefined}
              role={app === "farm" ? "region" : undefined}
              aria-label={app === "farm" ? "농업 화면" : undefined}
              className={isEnrolling ? "screen enrollment-screen" : app === "farm" ? "screen farm-screen" : "screen"}
              key={app === "insurance" ? [tab, step, claimView, tabScrollRequest].join(":") : [tab, detail?.id, work?.id, tabScrollRequest].join(":")}
            >
              {app === "farm" ? (
                !farmLogin ? (
                  tab === "회원가입" ? <FarmSignup initialRole={role}
                    onCancel={() => nav("홈")} onRegister={async (member, password) => {
                      setFarmSignupLoginId(member.loginId);
                      setRole(member.role === "EMPLOYER" ? "고용주" : "근로자");
                      nav("홈");
                      const loggedIn = await farmAuth.login(member.loginId, password);
                      if (loggedIn && farmLoginContext.current.app === "farm") { nav("홈"); notify("회원가입을 완료했어요."); }
                    }} /> : loginForm()
                ) : (
                  <>
                    {!isEmployer && <FarmFavoriteNotice hideChecking={tab === "마이페이지"} actions={farmFavoriteActions} titles={Object.fromEntries([...listedJobs.map(job => [job.id, job.title]), ...farmFavoriteActions.items.map(item => [item.posting.jobPostingId, item.posting.title]), ...(detail ? [[detail.id, detail.title]] : [])])} />}
                    {farmAuth.error && <p className="farm-auth-error" role="alert">{farmAuth.error}</p>}
                    {farmInsuranceGuide.notice && !farmInsuranceGuide.showGuide && <p className="fine" role="status">{farmInsuranceGuide.notice}</p>}
                    {!isEmployer && ["홈", "마이페이지"].includes(tab) && <>
                      {applicationCountQuery.loading && <p className="fine" role="status">전체 지원 건수를 확인하고 있어요.</p>}
                      {applicationCountQuery.error && !isApplicationSessionError(applicationCountQuery.error) && <ApplicationQueryError error={applicationCountQuery.error} onRetry={applicationCountQuery.refresh} onCheckSession={() => { void farmAuth.refresh(); }} />}
                    </>}
                    {!isEmployer && farmFavoriteActions.sessionError?.sessionChanged ? (
                      <ApplicationQueryError error={farmFavoriteActions.sessionError} onRetry={farmFavoriteActions.recheckSession} onCheckSession={() => { void farmAuth.refresh(); }} />
                    ) : !isEmployer && isApplicationSessionError(applicationCountQuery.error) ? (
                      <ApplicationQueryError error={applicationCountQuery.error!} onRetry={applicationCountQuery.refresh} onCheckSession={() => { void farmAuth.refresh(); }} />
                    ) : isEmployer && work && ["근무 확정", "근무 완료"].includes(work.status) ? (
                      <article className="farm-confirmed-detail">
                        <h2>{work.worker}</h2><p>{work.job.title}</p>
                        <FarmJobOverview job={work.job} openDays={countOpenDays(work.job)} conditionsOnly />
                        {work.status === "근무 확정" ? confirmedWorkActions(work) : <p role="status">근무 완료로 처리했어요.</p>}
                      </article>
                    ) : work ? (
                      <>
                        {work.reason && (
                          <Card tone="farm-work-change-reason">
                            <h3>{work.cancelledBy === "근로자" ? "본인이 기록한 취소" : "고용주가 기록한 변경"}</h3>
                            <p>
                              {work.category} · {work.reason}
                            </p>
                            <p>{work.at?.replace("T", " ")} (KST)</p>
                          </Card>
                        )}
                        <div className="farm-work-heading">
                          <Badge>{work.status}{work.demo ? " · 체험" : ""}</Badge>
                          <h2>
                            {day(work.date)}
                            <br />
                            {work.job.title}
                          </h2>
                        </div>
                        <Card>
                          <h3>{work.status === "지원 중" || work.status === "지원 취소" ? "지원한 근무 조건" : "확정 당시 근무 조건"}</h3>
                          <dl>
                            <dt>근로자</dt>
                            <dd>{work.worker}</dd>
                            <dt>작업지</dt>
                            <dd>{work.job.place}</dd>
                            <dt>시간대</dt>
                            <dd>GMT+09:00</dd>
                            <dt>일급</dt>
                            <dd>{money(work.job.wage)}</dd>
                            <dt>근무시간</dt>
                            <dd>
                              {work.job.start}–{work.job.end}
                            </dd>
                            <dt>무급 휴게 구간</dt>
                            <dd>{work.job.rest}</dd>
                          </dl>
                        </Card>
                        <FarmWorkplaceMap address={work.job.place} registeredPin={work.job.workplacePin} />
                        <WorkplaceWeather address={work.job.place} />
                        {!isEmployer && work.worker === "김하루" && ["지원 중", "근무 확정"].includes(work.status) && (
                          <div className="farm-work-detail-actions">
                            <button type="button" className="farm-cancel-action" disabled={!!workerCancellationBlockedReason(work)}
                              onClick={() => beginWorkerCancellation(work)}>{work.status === "지원 중" ? "지원 취소" : "근무 취소"}</button>
                            {workerCancellationBlockedReason(work) && <p>{workerCancellationBlockedReason(work)}</p>}
                          </div>
                        )}
                        {role === "고용주" && work.status === "근무 확정" ? (
                          <>
                            <button
                              className="primary"
                              onClick={() => setModal("근무 취소")}
                            >
                              이 근로자의 근무 취소
                            </button>
                            <button
                              className="secondary"
                              onClick={() => setModal("조기 종료")}
                            >
                              조기 종료 등록
                            </button>
                          </>
                        ) : (
                          <button
                            className="primary farm-compensation-button"
                            onClick={() => {
                              open("insurance");
                              if (work.status === "근무 취소") openClaimHistory();
                              else nav("MY");
                            }}
                          >
                            WONDAY 보험에서 보상 확인하기 ↗
                          </button>
                        )}
                      </>
                    ) : notificationTarget && farmMember && !farmAuth.operation && notificationTarget.memberId===farmMember.id && notificationTarget.role===farmMember.role ? (notificationTarget.role==="EMPLOYER" ? (
                      <FarmEmployerPostingDetail key={farmMember.id+":notification:"+notificationTarget.item.notificationId} query={employerPostingQuery} memberId={farmMember.id} postingId={notificationTarget.item.jobPostingId}
                        initialApplicant={{scheduleId:notificationTarget.item.workScheduleId,applicationId:notificationTarget.item.applicationId,workDate:notificationTarget.item.workDate,title:notificationTarget.item.title}}
                        selectionActions={farmSelection} recruitmentCloseActions={farmRecruitmentClose} earlyEndActions={farmEarlyEnd} scheduleUpdateActions={farmScheduleUpdate} workGroupUpdateActions={farmWorkGroupUpdate} scheduleCancellationActions={farmScheduleCancellation} postingRegionActions={farmPostingRegion} completionActions={farmWorkCompletion} workCancellationActions={farmWorkCancellation} workCancelAllActions={farmWorkCancelAll} changeReasonActions={farmChangeReason}
                        onBack={()=>nav("이력서 알림")} onCheckSession={()=>{void farmAuth.refresh();}}/>
                    ) : <><button type="button" className="text-button" onClick={()=>{nav("홈");setModal("알림");}}>← 알림으로</button><FarmApplicationHistory key={farmMember.id+":notification:"+notificationTarget.item.notificationId} memberId={farmMember.id} initialApplicationId={notificationTarget.item.applicationId} withdrawalActions={farmWithdrawal} onWithdrawalChanged={applicationCountQuery.refresh} confirmationActions={farmConfirmation} changeReasonActions={farmChangeReason} onCheckSession={()=>{void farmAuth.refresh();}} onOpenPosting={openFarmJob}/></>) : detail ? (isEmployer && farmMember ? (
                      <FarmEmployerPostingDetail key={farmMember.id + ":" + detail.id} query={employerPostingQuery} memberId={farmMember.id} postingId={detail.id} selectionActions={farmSelection} recruitmentCloseActions={farmRecruitmentClose} earlyEndActions={farmEarlyEnd} scheduleUpdateActions={farmScheduleUpdate} workGroupUpdateActions={farmWorkGroupUpdate} scheduleCancellationActions={farmScheduleCancellation} postingRegionActions={farmPostingRegion} completionActions={farmWorkCompletion} workCancellationActions={farmWorkCancellation} workCancelAllActions={farmWorkCancelAll} changeReasonActions={farmChangeReason}
                        onBack={() => { setDetail(null); }} onCheckSession={() => { void farmAuth.refresh(); }} />
                    ) : !isEmployer && farmMember && detail.serverPosting ? (
                      <FarmPostingDetail key={farmMember.id + ":" + detail.id} memberId={farmMember.id} postingId={detail.id}
                        favorite={farmFavorites.includes(detail.id)} onFavoriteChange={() => toggleFarmFavorite(detail)}
                        onCheckSession={() => { void farmAuth.refresh(); }}
                        onApplied={(result) => {
                          farmPostingQuery.refresh();
                          applicationCountQuery.refresh();
                          notify(result.status === 201 ? "지원 접수를 완료했어요." : "최초 접수 결과를 확인했어요.");
                          farmInsuranceGuide.begin();
                        }} />
                    ) : (
                      <article className="farm-job-detail">
                        <FarmJobOverview job={detail} openDays={countOpenDays(detail)} collapsible={isEmployer}
                          favorite={farmFavorites.includes(detail.id)} onFavoriteChange={!isEmployer ? () => toggleFarmFavorite(detail) : undefined} />
                        <section className="farm-detail-dates" aria-labelledby="farm-dates" ref={farmDatesRef}>
                        <h3 id="farm-dates">
                          {role === "고용주"
                            ? "지원자 관리"
                            : "일할 수 있는 날짜를 골라주세요"}
                        </h3>
                        {isEmployer && detailDates.length === 0 && <p className="farm-empty">현재 모집 중인 근무일이 없어요.</p>}
                        {!isEmployer ? (
                          <>
                            {!selectableDates.length && <p className="farm-dates-unavailable">현재 지원할 수 있는 날짜가 없어요.</p>}
                            {selectableDates.map(({ date, filled }) => (
                              <button className="date-row farm-apply-date" type="button" key={date}
                                aria-pressed={selected.includes(date)}
                                onClick={() => setSelected((previous) => previous.includes(date)
                                  ? previous.filter((value) => value !== date) : [...previous, date])}>
                                <span className="farm-apply-date-mark" aria-hidden="true"><FarmIcon name="check" /></span>
                                <span>
                                  <strong>{day(date)}</strong>
                                  <small>지원 가능 · {detail.count - filled}명 남음</small>
                                </span>
                              </button>
                            ))}
                            {unavailableDates.length > 0 && (
                              <details className="farm-unavailable-dates">
                                <summary>지원 이력·마감 날짜 {unavailableDates.length}개</summary>
                                <ul>
                                  {unavailableDates.map(({ date, status }) => (
                                    <li key={date}><span>{day(date)}</span><span>{status || "모집 마감"}</span></li>
                                  ))}
                                </ul>
                              </details>
                            )}
                          </>
                        ) : <FarmApplicantSchedule key={detail.id} dates={detailDates.map((item) => item.date)} applications={works.filter((entry) => entry.job.id === detail.id)}
                          renderApplication={(entry) => <div className="farm-schedule-application"><span><strong>{entry.worker}</strong>
                            <span className="badge farm-applicant-status" data-status={entry.status}>{entry.status}</span></span>{confirmedWorkActions(entry)}</div>}
                          renderDate={(d) => {
                          const info = detailDates.find((item) => item.date === d);
                          if (!info) return null;
                          const { filled, closed: dayClosed } = info;
                          return (
                            <div className="date-row" key={d}>
                                  <b>{day(d)}</b>
                                  <p>
                                    {filled}/{detail.count}명 확정{" "}
                                    {dayClosed && "· 모집 마감"}
                                  </p>
                                  {works
                                    .filter(
                                      (w) =>
                                        w.job.id === detail.id && w.date === d,
                                    )
                                    .map((w) => (
                                      <div className="applicant" key={w.id}>
                                        <span><strong>{w.worker}</strong><span className="badge farm-applicant-status" data-status={w.status}>{w.status}</span></span>
                                        {confirmedWorkActions(w)}
                                      </div>
                                    ))}
                                  <div className="inline-actions">
                                    <button
                                      onClick={() => {
                                        setClosed([...closed, detail.id + d]);
                                        setWorks(
                                          works.map((w) =>
                                            w.job.id === detail.id &&
                                            w.date === d &&
                                            w.status === "지원 중"
                                              ? { ...w, status: "미선정" }
                                              : w,
                                          ),
                                        );
                                        notify(
                                          "남은 지원자를 미선정 처리하고 모집을 마감했어요.",
                                        );
                                      }}
                                    >
                                      모집 마감
                                    </button>
                                    <button
                                      onClick={() => {
                                        if (
                                          works.some(
                                            (w) =>
                                              w.job.id === detail.id &&
                                              w.date === d &&
                                              ![
                                                "지원 중",
                                                "모집 취소",
                                              ].includes(w.status),
                                          )
                                        )
                                          return notify(
                                            "확정 이력이 있는 날짜는 변경할 수 없어요.",
                                          );
                                        setSelected([d]);
                                        setModal("일정 변경");
                                      }}
                                    >
                                      일정 변경
                                    </button>
                                    <button
                                      onClick={() => {
                                        if (
                                          works.some(
                                            (w) =>
                                              w.job.id === detail.id &&
                                              w.date === d &&
                                              ![
                                                "지원 중",
                                                "모집 취소",
                                              ].includes(w.status),
                                          )
                                        )
                                          return notify(
                                            "확정 이력이 있는 날짜는 제외할 수 없어요.",
                                          );
                                        const next = {
                                          ...detail,
                                          dates: detail.dates.filter(
                                            (x) => x !== d,
                                          ),
                                        };
                                        setJobs(
                                          jobs.map((j) =>
                                            j.id === detail.id ? next : j,
                                          ),
                                        );
                                        setDetail(next);
                                        setWorks(
                                          works.map((w) =>
                                            w.job.id === detail.id &&
                                            w.date === d
                                              ? { ...w, status: "모집 취소" }
                                              : w,
                                          ),
                                        );
                                        notify(
                                          "지원 내역에 모집 취소를 반영했어요.",
                                        );
                                      }}
                                    >
                                      모집 취소
                                    </button>
                                  </div>
                            </div>
                          );
                        }} />}
                        </section>
                        <FarmWorkplaceMap address={detail.place} registeredPin={detail.workplacePin} />
                        <WorkplaceWeather address={detail.place} />
                      </article>
                    )) : (
                      <>
                        {tab === "홈" && (<>
                          {isEmployer && <FarmEmployerQueryNotice compact query={employerPostingQuery} onCheckSession={() => { void farmAuth.refresh(); }} />}
                          <FarmHome serverJobsContent={!isEmployer && farmMember && !farmAuth.operation ? <FarmServerHomeJobs onRefreshFavorites={farmFavoriteActions.refresh} baseQuery={farmPostingQuery} key={farmMember.id} memberId={farmMember.id} onSettings={()=>openFarmProfile("맞춤 설정")} onOpen={openFarmJob} onCheckSession={()=>{void farmAuth.refresh();}} favoriteIds={farmFavorites} onFavorite={toggleFarmFavorite} onPostingIds={receiveHomePostingIds}/> : undefined} onRefresh={isEmployer ? employerPostingQuery.refresh : () => { farmPostingQuery.refresh(); farmFavoriteActions.refresh(); }} refreshDisabled={isEmployer ? employerPostingQuery.loading || !!employerPostingQuery.error : farmPostingQuery.loadingMore} employerSummary={employerPostingQuery.data?.summary} key={farmMemberId + ":" + role} serverMode serverPending={isEmployer ? !employerPostingQuery.data : farmPostingQuery.status !== "success"} displayName={farmMember?.name} employer={isEmployer} favoriteIds={farmFavorites} onToggleFavorite={isEmployer ? undefined : toggleFarmFavorite}
                            jobs={isEmployer ? listedJobs : openFarmJobs}
                            preferences={farmPreferences} availableDates={availableFarmDates}
                            onSettings={() => openFarmProfile("맞춤 설정")} onOpen={openFarmJob}

                            applicationCount={isEmployer ? listedJobs.length : appliedJobCount} favoriteCount={isEmployer ? listedJobs.filter((job) => countOpenDays(job) > 0).length : favoriteCount}
                            onManage={() => isEmployer ? nav("내 공고") : openFarmProfile()}
                            onCreate={() => nav("공고 등록")}
                            onBookmarks={() => openFarmProfile("찜한 일자리")} />

                        </>)}
                        {["일자리", "내 공고"].includes(tab) && (<>
                          {isEmployer ? <FarmEmployerQueryNotice compact query={employerPostingQuery} onCheckSession={() => { void farmAuth.refresh(); }} /> : farmBrowseMode !== "맞춤 일자리" ? <FarmPostingQueryNotice query={farmPostingQuery} onCheckSession={() => { void farmAuth.refresh(); }} /> : null}
                          <FarmJobList refreshDisabled={isEmployer && (employerPostingQuery.loading || !!employerPostingQuery.error)} onRefresh={isEmployer ? employerPostingQuery.refresh : farmPostingQuery.refresh} key={farmMemberId + ":" + role} serverMode serverPending={isEmployer ? !employerPostingQuery.data : farmPostingQuery.status !== "success"} regionContent={isEmployer ? (employerPostingQuery.data ? <FarmWorkManagement serverMode onOpenWorker={setWork} jobs={ownedJobs} works={[]} selectedFarmId={managementFarmId} onChooseFarm={setManagementFarmId} onOpen={openFarmJob} openDays={countOpenDays} onCreate={() => nav("공고 등록")} /> : <p className="fine">내 공고를 조회한 뒤 농장별 현황을 확인할 수 있어요.</p>) : undefined} employer={isEmployer} jobs={listedJobs} favoriteIds={farmFavorites} onToggleFavorite={isEmployer ? undefined : toggleFarmFavorite}
                            mode={farmBrowseMode} onModeChange={openFarmList} filters={farmFilters}
                            onFilterChange={setFarmFilters} preferences={farmPreferences}
                            serverSearchKey={JSON.stringify(effectiveServerSearch)}
                            serverRegionContent={!isEmployer && farmMember ? <FarmServerRegionMap key={farmMemberId} memberId={farmMember.id} selectedCode={selectedMapRegion}
                              onChooseCode={code => setMapRegion({ memberId: farmMemberId, code })} onCheckSession={() => { void farmAuth.refresh(); }} /> : undefined}
                            serverMatchedContent={<FarmMatchedJobs actions={farmPreferenceActions} query={matchedQuery} onSettings={()=>openFarmProfile("맞춤 설정")} onOpen={openFarmJob} onCheckSession={()=>{void farmAuth.refresh();}} favoriteIds={farmFavorites} onToggleFavorite={toggleFarmFavorite}/>}
                            serverSearchContent={!isEmployer && farmMember ? <FarmServerSearchControls key={farmMemberId} memberId={farmMember.id} applied={appliedServerSearch} onCheckSession={() => { void farmAuth.refresh(); }}
                              onApply={value => setServerSearch({ memberId: farmMemberId, value })} /> : undefined}
                            searchFilters={farmSearchFilters} onSearchFilterChange={setFarmSearchFilters}
                            onSettings={() => openFarmProfile("맞춤 설정")} onOpen={openFarmJob}
                            openDays={countOpenDays} availableDates={availableFarmDates} />
                          {!isEmployer && farmBrowseMode !== "맞춤 일자리" && <FarmPostingQueryPages query={farmPostingQuery} hideRefresh />}
                        </>)}
                        {isEmployer && tab === "이력서 알림" && farmMember && !farmAuth.operation && <FarmNotifications actions={farmNotificationActions} key={farmMember.id+":EMPLOYER"} memberId={farmMember.id} role="EMPLOYER" onOpen={openFarmNotification} onCheckSession={()=>{void farmAuth.refresh();}}/>}
                        {tab === "공고 등록" && isEmployer && farmMember && (
                          <FarmJobCreate key={farmMember.id} memberId={farmMember.id} creation={jobCreation}
                            onCheckSession={() => { void farmAuth.refresh(); }}
                            onMyJobs={() => { setDetail(null); nav("내 공고"); employerPostingQuery.refresh(); }} />

                        )}
                        {tab === "내 근무" && farmMember && (
                          <>
                            <h2>차곡차곡, 나의 하루</h2>
                            <FarmApplicationHistory withdrawalActions={farmWithdrawal} onWithdrawalChanged={applicationCountQuery.refresh} confirmationActions={farmConfirmation} changeReasonActions={farmChangeReason} key={farmMemberId + ":" + applicationListVisit} memberId={farmMember.id}
                              onCheckSession={() => { void farmAuth.refresh(); }} onOpenPosting={openFarmJob} />
                          </>
                        )}
                        {tab === "마이페이지" && (<>
                          {isEmployer && <FarmEmployerQueryNotice compact query={employerPostingQuery} onCheckSession={() => { void farmAuth.refresh(); }} />}
                          <FarmProfile displayName={farmMember?.name} employer={isEmployer} registerSalaryAccount={registerSalaryAccount} onEditProfile={page => {farmProfileReturnToSource.current = false;setFarmProfilePage(page);}}
                            salaryAccountContent={!isEmployer && farmMember && !farmAuth.operation
                              ? <FarmServerSalaryAccountCard key={farmMemberId} memberId={farmMember.id} initiallyEditing={registerSalaryAccount} onInitialEditConsumed={consumeSalaryAccountRegistration}
                                  onCheckSession={() => { void farmAuth.refresh(); }} /> : undefined}
                            metrics={isEmployer ? [
                              ["등록 공고", employerPostingQuery.data?.summary.postingCount ?? "—"],
                              ["모집 중", employerPostingQuery.data?.summary.recruitingPostingCount ?? "—"],
                              ["지원자", employerPostingQuery.data?.summary.applicantCount ?? "—", "명"],
                              ["지원 대기", employerPostingQuery.data?.summary.pendingCount ?? "—", "명"],
                            ] : [
                              ["지원한 일자리", appliedJobCount],
                              ["찜한 일자리", favoriteCount],
                              ["맞춤 일자리", isEmployer?matchedFarmJobs.length:"보기", isEmployer?"건":""],
                            ]}
                            activeMetric={farmProfilePage}
                            onMetricSelect={isEmployer ? undefined : (index) => {
                              const pages = ["지원한 일자리", "찜한 일자리", "맞춤 일자리"] as const;
                              const page = pages[index];
                              if (page) {
                                if (page === "지원한 일자리") { nav("내 근무"); return; }
                                setFarmProfilePage(page);
                              }
                            }}
                            onManage={() => nav("내 공고")} onCreate={() => nav("공고 등록")}
                            onResumeManagement={() => nav("이력서 알림")}
                            onInsurance={() => setModal("보험 앱으로 이동할까요?")}
                            logoutPending={farmAuth.operation === "logout"}
                            onLogout={() => { void handleFarmLogout(); }}>
                            {!isEmployer && <FarmProfileJobs page={farmProfilePage} onPageChange={setFarmProfilePage}
                              preferencesContent={<FarmPreferencesEditor key={farmMember.id} memberId={farmMember.id} actions={farmPreferenceActions} editing={farmProfilePage==="맞춤 설정"} onEdit={()=>setFarmProfilePage("맞춤 설정")} onClose={()=>closeFarmProfileEditor("preferences")} onSaved={()=>setFarmProfilePage(current=>current==="맞춤 설정"?"맞춤 일자리":current)} onCheckSession={()=>{void farmAuth.refresh();}}/>}
                              saved={<FarmServerFavorites actions={farmFavoriteActions} onOpen={openFarmJob} onBrowse={() => openFarmList()} />}
                              matched={isEmployer ? (matchedFarmJobs.length ? matchedFarmJobs.map(farmJobCard) : null) : <FarmMatchedJobs actions={farmPreferenceActions} query={matchedQuery} onSettings={()=>openFarmProfile("맞춤 설정")} onOpen={openFarmJob} onCheckSession={()=>{void farmAuth.refresh();}} favoriteIds={farmFavorites} onToggleFavorite={toggleFarmFavorite}/>}
                              jobs={listedJobs} preferences={farmPreferences}
                              onSavePreferences={(value) => {
                                setFarmPreferences(value);
                                setFarmProfilePage("맞춤 일자리");
                                notify("관심 조건을 저장했어요.");
                              }}
                              resume={{summary:"",experience:""}} onSaveResume={() => {}}
                              resumeContent={<FarmServerResume actions={farmResumeActions} editing={farmProfilePage === "이력서·경력"} onEdit={()=>setFarmProfilePage("이력서·경력")} onClose={()=>closeFarmProfileEditor("resume")}/>}
                              onBrowse={() => openFarmList()} />}
                          </FarmProfile>
                        </>)}
                      </>
                    )}
                  </>
                )
              ) : !insLogin && (isEnrolling || ["MY", "보험료 납입"].includes(tab) || (tab === "보험금 청구" && !isClaimGuide)) ? (
                loginForm(true)
              ) : isEnrolling ? (
                <>
                  <h2>{enrollmentSteps[step].title}</h2>
                  <Card>
                    {step === 0 ? (
                      insuranceAuth.member && <InsurancePlatformLink key={insuranceAuth.member.id} member={insuranceAuth.member}
                        onStatus={handlePlatformLinkStatus} onComplete={handlePlatformLinkComplete} onSessionCheck={handlePlatformSessionCheck} onSessionExpired={handleInsuranceSessionExpired} />
                    ) : step === 1 ? (
                      <div className="identity-success" role="status"><h3>{linked ? "농업 본인 확인과 연동을 완료했어요" : "농업 계정 연동을 다시 확인해 주세요"}</h3>
                        {!linked && <button className="secondary" onClick={() => setStep(0)}>연동 확인으로 돌아가기</button>}</div>
                    ) : productId !== null && insuranceAuth.member ? (
                      <InsuranceEnrollment key={`${insuranceAuth.member.id}:${productId}`} productId={productId} member={insuranceAuth.member}
                        onCreated={handleContractCreated} onBrowseProducts={browseEnrollmentProducts} onLink={confirmEnrollmentLink} onSessionCheck={handlePlatformSessionCheck} onSessionExpired={handleInsuranceSessionExpired} />
                    ) : <p role="alert">상품 목록에서 가입할 상품을 다시 선택해 주세요.</p>}
                  </Card>
                </>
              ) : (
                <>
                  {tab === "홈" && (
                    <div className="insurance-home">
                      <TodayWeather region={weatherRegion} onRegionChange={setWeatherRegion} />
                      <section className="insurance-hero" aria-labelledby="parametric-banner-title">
                        <h2 id="parametric-banner-title"><span className="wonday-wordmark">WON데이</span> 파라메트릭 보험</h2>
                        <p className="insurance-banner-copy">날씨에 흔들리는 농촌의 하루에, 든든한 안심을</p>
                        <button onClick={() => nav("상품")}>
                          보험 상품 보기 <span aria-hidden="true">↗</span>
                        </button>
                      </section>
                      <nav className="quick-actions" aria-label="보험 바로가기">
                        {([
                          ["보험금 청구", "claim"],
                          ["보험료 납입", "payment"],
                          ["상품", "products"],
                          ["MY", "profile"],
                        ] as const).map(([label, icon]) => (
                          <button key={label} onClick={() => nav(label)}>
                            <span aria-hidden="true"><InsuranceIcon name={icon} /></span>
                            {label}
                          </button>
                        ))}
                      </nav>
                      <section className="home-insurance-summary" aria-labelledby="home-insurance-summary-title">
                        <h3 id="home-insurance-summary-title">내 보험 현황</h3>
                        <div className="home-insurance-counts">
                          <button onClick={() => nav("MY")}>
                            <span>가입한 보험</span>
                            {insLogin && insuranceAuth.member ? <InsuranceContractCount key={insuranceAuth.member.id} onSessionExpired={handleInsuranceSessionExpired} /> : <strong>계약 조회</strong>}
                          </button>
                          <button onClick={() => openClaimHistory("진행 중")}>
                            <span>진행 중 청구</span>
                            {insLogin ? <InsuranceClaimCount query={claimQuery} /> : <strong>청구 조회</strong>}
                          </button>
                        </div>
                      </section>
                      <button type="button" className="card home-claim-guide" aria-label="작업 전 취소 보상 안내" aria-haspopup="dialog" onClick={() => setModal("보상 안내")}>
                        <span className="home-claim-guide-title">작업 전 취소, 어떻게 보상받나요?</span>
                        <span className="home-claim-guide-copy">
                          근무 전날·당일 시작 전 기상 사유로 취소된 확정 근무를 확인하고 약정한
                          기상 기준으로 심사해요.
                        </span>
                        <span className="text-button">
                          보상 기준 살펴보기 →
                        </span>
                      </button>
                    </div>
                  )}
                  {tab === "상품" && (
                    <InsuranceProducts onSelect={(selectedProduct) => {
                      setProduct(selectedProduct.name);
                      setProductId(selectedProduct.id);
                      setModal("상품 상세");
                    }} />
                  )}
                  {tab === "MY" && (
                    <>
                      <div className="insurance-page-intro my-intro">
                        <span className="my-profile-mark" aria-hidden="true"><Mark purple /></span>
                        <div><h2>{insuranceName}님</h2><p>나의 보험</p></div>
                      </div>
                      {enrollmentComplete && createdContract && createdContract.memberId === insuranceAuth.member?.id && (
                        <>
                          <h2>보험 가입이 완료됐어요</h2>
                          <p role="status">{createdContract.contract.productName} · 계약 번호 {createdContract.contract.id}</p>
                          <p>보장 기간: {contractTime(createdContract.contract.coverageFrom)}부터 {contractTime(createdContract.contract.coverageTo)} 직전까지</p>
                          <EnrollmentProgress step={enrollmentSteps.length} />
                        </>
                      )}
                      {insuranceAuth.member && <InsuranceContractList key={insuranceAuth.member.id} onSessionCheck={handlePlatformSessionCheck} onSessionExpired={handleInsuranceSessionExpired} />}
                      <div className="insurance-settings">
                        <div className="insurance-my-menu" role="group" aria-label="MY 서비스">
                          <button type="button" aria-expanded={myAction === "account"} aria-controls="my-account-panel" onClick={() => setMyAction(myAction === "account" ? null : "account")}><span className="my-menu-icon account"><InsuranceIcon name="account" /></span><strong>MY 계좌</strong><small>계좌 등록·관리</small></button>
                          <button type="button" onClick={() => nav("보험료 납입")}><span className="my-menu-icon payment"><InsuranceIcon name="payment" /></span><strong>보험료 납입</strong><small>납입 내역 확인</small></button>
                          <button ref={platformLinkTrigger} type="button" aria-expanded={myAction === "platform"} aria-controls="my-platform-panel" onClick={() => setMyAction(myAction === "platform" ? null : "platform")}><span className="my-menu-icon platform"><InsuranceIcon name="link" /></span><strong>플랫폼 연동</strong><small>농업 계정 연결</small></button>
                          <button type="button" aria-expanded={myAction === "salary"} aria-controls="my-salary-panel" onClick={() => setMyAction(myAction === "salary" ? null : "salary")}><span className="my-menu-icon salary"><InsuranceIcon name="salary" /></span><strong>급여계좌 연동</strong><small>리워드 대상 확인</small></button>
                        </div>
                        <div id="my-account-panel" hidden={myAction !== "account"}>{insuranceAuth.member && myAction === "account" && <InsuranceAccountCard key={`account:${insuranceAuth.member.id}`} initiallyEditing onSessionCheck={handlePlatformSessionCheck} />}</div>
                        {insuranceAuth.member && <section id="my-platform-panel" hidden={myAction !== "platform"} className="insurance-my-action-card card" aria-label={`${agriworkName} 연동`}>
                          <h3>{agriworkName} 연동</h3>
                          <p>본인 확인 후 농업 계정의 확정 근무·근무 조건·취소 기록을 보험 가입과 보상 심사에 사용해요.</p>
                            <InsurancePlatformLink key={`${insuranceAuth.member.id}:${platformLinkRevision}`} member={insuranceAuth.member} hideTitle
                              onStatus={handlePlatformLinkStatus} onSessionCheck={handlePlatformSessionCheck} onSessionExpired={handleInsuranceSessionExpired} />
                        </section>}
                        <div id="my-salary-panel" hidden={myAction !== "salary"}>{insuranceAuth.member && <InsuranceSalaryReward key={insuranceAuth.member.id}
                          link={platformLink?.memberId === insuranceAuth.member.id ? platformLink.status : null}
                          onSessionCheck={handlePlatformSessionCheck} onRefreshLink={handleRewardLinkRefresh} onSessionExpired={handleInsuranceSessionExpired} />}</div>
                      </div>
                      {insuranceAuth.member && <InsuranceConsentDraftSummary key={`consent-draft:${insuranceAuth.member.id}`} />}
                      <button
                        className="secondary"
                        disabled={insuranceAuth.operation !== null}
                        onClick={handleInsuranceLogout}
                      >
                        {insuranceAuth.operation === "logout" ? "로그아웃 중…" : "보험 앱 로그아웃"}
                      </button>
                      <InsuranceAuthMessage auth={insuranceAuth}/>
                    </>
                  )}
                  {tab === "보험료 납입" && (
                    <>
                      <h2>보험료 납입</h2>
                      <p>{usingSamples
                        ? "예시 계약의 보험료 납입을 체험할 수 있어요."
                        : "계약별 납입 내역과 남은 횟수를 확인하세요."}</p>
                      {displayedPolicies.map((policy, index) => (
                        <PolicyPaymentCard
                          key={index}
                          policy={policy}
                          sample={usingSamples}
                          billing
                          onPay={() => { setPremiumIndex(index); setModal("모의 납입"); }}
                        />
                      ))}
                    </>
                  )}
                  {isClaimGuide && <ClaimGuide category={claimCategory} onChange={setClaimCategory} />}
                  {tab === "보험금 청구" && claimView === "history" && (
                    <>
                      <div className="insurance-page-intro claim-intro"><h2>청구현황</h2></div>
                      <InsuranceClaimList key={`${insuranceAuth.member?.id}:${serverClaimId ?? "list"}`} initialSelectedId={serverClaimId} query={claimQuery} filter={filter}
                        onFilter={setFilter} onSessionCheck={handlePlatformSessionCheck} />
                    </>
                  )}
                </>
              )}
            </div>
            {app === "insurance" && tab === "홈" && !isEnrolling && !modal && <InsuranceConsultation auth={insuranceAuth}
              onSessionExpired={handleInsuranceSessionExpired} onSignup={() => setModal("보험 회원가입")} />}
            {isClaimGuide && (
              <div className="claim-guide-footer">
                <button className="secondary" onClick={() => openClaimHistory()}>청구현황 확인</button>
                <button className="primary" disabled={claimCategory !== "기후"} onClick={showClaimForm}>보험금 청구</button>
              </div>
            )}
            {isEnrolling ? (
              insLogin && step === 1 && (
                <div className="enrollment-footer">
                  <button className="primary" disabled={!linked} onClick={advanceEnrollment}>
                    확인하고 다음으로
                    <span aria-hidden="true">↗</span>
                  </button>
                </div>
              )
            ) : (<>
              {canApply && detail && (
              <footer className="farm-apply-footer">
                <button className="primary" disabled={!selectableDates.length} onClick={() => {
                  if (selectedDates.length) applyToJob(detail);
                  else {
                    const firstDate = farmDatesRef.current?.querySelector<HTMLButtonElement>(".farm-apply-date");
                    firstDate?.scrollIntoView({ block: "center" });
                    firstDate?.focus({ preventScroll: true });
                  }
                }}>
                  {selectedDates.length ? `${selectedDates.length}개 날짜에 지원하기`
                    : selectableDates.length ? "지원 날짜 보기" : "지원 가능한 날짜가 없어요"}
                  <FarmIcon name="arrow" />
                </button>
              </footer>
              )}
            {!isAuthScreen && <nav className="bottom-nav" aria-label={app === "insurance" ? "보험 메뉴" : `${agriworkName} 메뉴`}>
              {tabs.map((t, i) => (
                <button
                  key={t}
                  className={[isTabActive(t) ? "active" : "", app === "farm" && t === "홈" ? "farm-home-nav-button" : ""].filter(Boolean).join(" ")}
                  aria-current={isTabActive(t) ? "page" : undefined}
                  onClick={() => {
                    setTabScrollRequest((previous) => previous + 1);
                    if (app === "insurance" && t === "MY") setMyAction(null);
                    farmScreenHistory.current = [];
                    setModal("");
                    setRegisterSalaryAccount(false);
                    setSelected([]);
                    setServerClaimId(undefined);
                    setManagementFarmId("");
                    if (app === "farm" && t === "WONDAY") setModal("보험 앱으로 이동할까요?");

                    else if (app === "farm" && t === "MY") nav("마이페이지", false);
                    else if (app === "farm" && t === "알림") setModal("알림");
                    else nav(t);
                  }}
                >
                  <span aria-hidden="true">
                    {app === "farm" && t === "WONDAY" ? <FarmIcon name="shield" /> :
                      app === "insurance" ? <InsuranceIcon name={insuranceTabIcons[i]} /> :
                      farmTabIcons[i] === "plus" ? <FarmIcon name="plus" /> :
                      farmTabIcons[i] === "calendar" ? <FarmIcon name="calendar" /> :
                      farmTabIcons[i] === "grid" ? <FarmIcon name="grid" /> :
                      <InsuranceIcon name={farmTabIcons[i]} />}
                  </span>
                  {t}
                </button>
              ))}
            </nav>}
            </>)}
          </>
        )}
        {insuranceLaunching && <div className="insurance-launch-splash" role="status" aria-live="polite">
          <img src={wooriSymbol} width={64} height={64} alt="우리금융그룹 로고" />
          <strong className="insurer-wordmark">우리 WON데이 보험</strong>
          <span className="insurance-connecting-spinner" aria-hidden="true" />
          <p>WON데이 보험으로 연결 중</p>
        </div>}
        {platformLaunching && <div className="platform-launch-splash" role="status" aria-live="polite">
          <img src={agriworkLogo} alt="도농인력중개플랫폼" />
          <span className="platform-launch-spinner" aria-hidden="true" />
          <strong>도농인력중개플랫폼으로 이동 중</strong>
          <p>급여 수령 계좌 등록 화면을 준비하고 있어요.</p>
        </div>}
        <div className="home-indicator" />
        {toast && (
          <div className="toast" role="status">
            ✓ {toast}
          </div>
        )}
        {modal === "보상 안내" && <WeatherCoverageGuide onClose={() => setModal("")} />}
        {modal && modal !== "보상 안내" && (
          <div className="modal-shade" onClick={() => setModal("")}>
            <section
              className="sheet"
              role="dialog"
              aria-modal="true"
              aria-label={modal}
              onClick={(e) => e.stopPropagation()}
            >
              {modal === "보험 회원가입" ? <header className="insurance-signup-sheet-top">
                <div className="sheet-handle" />
                <button type="button" className="sheet-close" aria-label="닫기" onClick={() => setModal("")}>×</button>
              </header> : <>              {modal === "지원 완료" ? <button type="button" className="farm-application-dismiss-top" aria-label="지원 완료 창 닫기" onClick={() => setModal("")}><span className="sheet-handle" /></button> : <div className="sheet-handle" />}
              <button
                className="sheet-close"
                aria-label="닫기"
                onClick={() => setModal("")}
              >
                ×
              </button>
              </>}
              <h2 hidden={modal === "보험 회원가입"} onClick={modal === "지원 완료" ? () => setModal("") : undefined}>{modal === "취소 확인" && cancellationTarget ? cancellationTarget.status === "지원 중" ? "지원을 취소할까요?" : "근무를 취소할까요?" : modal === "보험 앱으로 이동할까요?" ? (insuranceHandoffEnglish ? "WONday Insurance" : "WONDAY 보험") : modal}</h2>
              {modal === "보험 앱으로 이동할까요?" ? <FarmApplicationBanner handoff english={insuranceHandoffEnglish} onInsurance={launchInsurance} onDismiss={() => setModal("")} /> : modal === "지원 완료" ? (
                <FarmApplicationBanner statusNotice={farmInsuranceGuide.notice} onInsurance={() => { setModal(""); setApp("insurance"); nav("상품"); }} onDismiss={() => {
                  setModal("");
                  setApp("farm");
                  nav("내 근무");
                }} />
              ) : modal === "취소 확인" && cancellationTarget ? (
                <form className="farm-worker-cancel-form" onSubmit={(event) => {
                  event.preventDefault();
                  const current = works.find((entry) => entry.id === cancellationTarget.id);
                  if (!current || current.worker !== "김하루" || isEmployer) return;
                  const reason = String(new FormData(event.currentTarget).get("reason") ?? "");
                  const next = cancelWorkerWork(current, reason);
                  if (!next) return notify(workerCancellationBlockedReason(current) || "취소 사유를 입력해 주세요.");
                  setWorks(works.map((entry) => entry.id === next.id ? next : entry));
                  if (work?.id === next.id) setWork(next);
                  setModal("");
                  setCancellationTarget(null);
                  notify(next.status + "가 완료되었어요.");
                }}>
                  <p>{day(cancellationTarget.date)} · {cancellationTarget.job.title}</p>
                  <p>선택한 날짜의 본인 {cancellationTarget.status === "지원 중" ? "지원만" : "근무만"} 취소돼요.</p>
                  <label>취소 사유<textarea name="reason" required maxLength={500} placeholder="취소하는 이유를 입력해 주세요." /></label>
                  {cancellationTarget.status === "근무 확정" && <p className="fine">본인이 취소한 근무는 WONDAY 당일 기상 취소 보상 대상에 포함되지 않아요.</p>}
                  <div className="farm-cancel-confirm-actions">
                    <button type="button" className="secondary" onClick={() => setModal("")}>돌아가기</button>
                    <button type="submit" className="farm-cancel-confirm">{cancellationTarget.status === "지원 중" ? "지원 취소 확정" : "근무 취소 확정"}</button>
                  </div>
                </form>
              ) : modal === "근무 완료" && work ? (
                <div>
                  <p>{work.worker} · {day(work.date)}</p><p>{work.job.title}</p>
                  <p>이 근로자의 근무를 완료 처리할까요?</p>
                  <p className="fine">근무 상태만 변경되며 실제 급여 이체는 진행되지 않아요.</p>
                  <div className="farm-salary-actions">
                    <button type="button" className="secondary" onClick={() => setModal("")}>돌아가기</button>
                    <button type="button" className="primary" onClick={() => {
                      const current = works.find((entry) => entry.id === work.id);
                      if (!isEmployer || current?.status !== "근무 확정" || !ownedJobs.some((job) => job.id === current.job.id)) return;
                      const next = { ...current, status: "근무 완료" };
                      setWorks(works.map((entry) => entry.id === next.id ? next : entry)); setWork(next); setModal(""); notify("근무 완료로 처리했어요.");
                    }}>근무 완료 처리</button>
                  </div>
                </div>
              ) : ["근무 취소", "조기 종료"].includes(modal) && work ? (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    const f = new FormData(e.currentTarget);
                    const at = new Intl.DateTimeFormat("sv-SE", {
                      timeZone: "Asia/Seoul",
                      year: "numeric",
                      month: "2-digit",
                      day: "2-digit",
                      hour: "2-digit",
                      minute: "2-digit",
                      hour12: false,
                    })
                      .format(new Date())
                      .replace(" ", "T");
                    if (
                      modal === "근무 취소" &&
                      at >= work.date + "T" + work.job.start
                    )
                      return notify(
                        "시작 시각 이후에는 조기 종료로 등록해 주세요.",
                      );
                    const next: Work = {
                      ...work,
                      status: modal,
                      cancelledBy: modal === "근무 취소" ? "고용주" : work.cancelledBy,
                      category: String(f.get("category")),
                      reason: String(f.get("reason")),
                      at:
                        modal === "조기 종료"
                          ? work.date + "T" + f.get("end")
                          : at,
                    };
                    setWorks(works.map((w) => (w.id === next.id ? next : w)));
                    setWork(next);
                    setModal("");
                    notify("선택한 근로자의 변경 내용을 기록했어요.");
                  }}
                >
                  <p>
                    {work.worker} · {day(work.date)}
                  </p>
                  <label>
                    사유 구분
                    <select name="category">
                      <option>기상</option>
                      <option>농장 사정</option>
                      <option>기타</option>
                    </select>
                  </label>
                  <label>
                    상세 사유
                    <textarea name="reason" required />
                  </label>
                  {modal === "조기 종료" && (
                    <label>
                      실제 종료 시각
                      <input
                        type="time"
                        name="end"
                        min={work.job.start}
                        max={work.job.end}
                        required
                      />
                    </label>
                  )}
                  <button className="primary">{modal} 확정</button>
                </form>
              ) : modal === "일정 변경" && detail ? (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    const f = new FormData(e.currentTarget);
                    const start = String(f.get("start"));
                    const end = String(f.get("end"));
                    const rs = String(f.get("rs"));
                    const re = String(f.get("re"));
                    if (!(start < rs && rs < re && re < end))
                      return notify("근무 및 휴게 구간을 확인해 주세요.");
                    const changed = {
                      ...detail,
                      start,
                      end,
                      rest: rs + "–" + re,
                      id: Math.max(0, ...jobs.map((job) => job.id)) + 1,
                      dates: selected,
                    };
                    const original = {
                      ...detail,
                      dates: detail.dates.filter((d) => !selected.includes(d)),
                    };
                    setJobs([
                      ...jobs.filter((j) => j.id !== detail.id),
                      ...(original.dates.length ? [original] : []),
                      changed,
                    ]);
                    setWorks(
                      works.map((w) =>
                        w.job.id === detail.id && selected.includes(w.date)
                          ? { ...w, job: changed }
                          : w,
                      ),
                    );
                    setDetail(changed);
                    setModal("");
                    notify("선택한 날짜의 일정이 변경되었어요.");
                  }}
                >
                  <p>{selected.map(day).join(", ")}</p>
                  {[
                    ["start", "시작", detail.start],
                    ["end", "종료", detail.end],
                    ["rs", "휴게 시작", detail.rest.split("–")[0]],
                    ["re", "휴게 종료", detail.rest.split("–")[1]],
                  ].map(([n, l, v]) => (
                    <label key={n}>
                      {l}
                      <input type="time" name={n} defaultValue={v} required />
                    </label>
                  ))}
                  <button className="primary">변경 저장</button>
                </form>
              ) : modal === "상품 상세" && productId !== null ? (
                <InsuranceProductDetail key={productId} productId={productId} onContinue={(detail) => {
                      // 상세 조회로 확인한 상품 이름을 가입 화면에 전달한다. 최종 약관은 가입 전 다시 조회한다.
                      setProduct(detail.product.name);
                      setModal("");
                      if (!insLogin) {
                        nav("MY");
                        setPendingJoin(true);
                        notify("가입하려면 먼저 로그인해 주세요.");
                      } else {
                        startEnrollment();
                      }
                    }} />
              ) : modal === "모의 납입" && displayedPolicies[premiumIndex] ? (
                <PremiumPaymentForm
                  policy={displayedPolicies[premiumIndex]}
                  availableHoneyMoney={availableHoneyMoney}
                  onRegisterSalaryAccount={openSalaryAccountRegistration}
                  onConfirm={(method, honeyMoney) => payPremium(premiumIndex, method, honeyMoney)}
                />
              ) : modal === "수동 접수" ? (
                <>
                  <ClaimDocuments />
                  <p>기상 사유로 근무 전날 00:00부터 근무 시작 직전까지 취소된 근무는 서버에서 자동 접수 조건을 확인해요. 시간 기준은 GMT+9예요.</p>
                  <p>취소 내역은 매일 18시에 확인해요. 직접 접수 기능은 준비 중이며, 이 화면에서는 접수를 새로 생성하지 않아요.</p>
                  <button className="primary claim-history-confirm" onClick={() => { setModal(""); openClaimHistory(); }}>접수된 보상 내역 확인</button>
                </>
              ) : modal === "알림" && app === "farm" && farmMember && !farmAuth.operation ? (
                <FarmNotifications actions={farmNotificationActions} key={farmMember.id+":"+farmMember.role} memberId={farmMember.id} role={farmMember.role} onOpen={openFarmNotification} onCheckSession={()=>{void farmAuth.refresh();}} onClose={()=>setModal("")}/>
              ) : modal === "알림" && app === "insurance" ? (
                <ServerClaims auth={insuranceAuth} notifications onOpen={(id) => { setServerClaimId(id); setModal(""); openClaimHistory(); }} />
              ) : modal === "보험 회원가입" ? (
                <InsuranceSignup auth={insuranceAuth} onSuccess={handleInsuranceSignupSuccess} onLoginRequired={loginId=>{if(insuranceContext.current!=="insurance")return;setInsuranceSignupLoginId(loginId);setModal("");nav("MY");notify("회원가입을 완료했어요. 가입한 아이디로 로그인해 주세요.");}}/>
              ) : (
                <p>
                  {modal === "알림"
                      ? "새 알림이 없어요. 지원 및 근무 변경은 내 근무에서 확인하세요."
                      : `${agriworkName}에서 날짜별 일을 찾고, WONDAY 보험에서 보장을 확인하세요. 계정 연동·보험 가입·계약·보상 조회는 보험 서버를 이용합니다. 취소 보상 기준은 가입 약관을 확인해 주세요. 보험료 납입은 시연용입니다.`}
                </p>
              )}
            </section>
          </div>
        )}
      </main>
    </div></FarmFavoriteContext.Provider>
  );
}
export default App;
