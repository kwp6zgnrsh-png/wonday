import {useDayCollection,useDayAccessFailure} from "../hooks/dayCollectionContext";
import { useCallback, useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminClaim, getAdminIdentity } from "../api/adminClaimApi";
import { getWeatherStations } from "../api/adminWeatherApi";
import type { PendingWeatherRetry } from "../api/adminWeatherApi";
import { loadAdminPage, loadClaimIds, loadSelection, loadWeatherAttempts, loadWeatherOriginal, rejectAdminClaim, reviewAdminClaim } from "../api/adminWorkspaceApi";
import type { WorkspaceRow, Selection } from "../api/adminWorkspaceApi";
import { useAdminCursorQuery, useAdminQuery } from "../hooks/useAdminQuery";
import { Contracts, Customers, Reviews, Payments, DecisionDialog } from "./CustomerOperations";
import WeatherRetryAction from "../components/WeatherRetryAction";
import { useClaimPayout } from "../hooks/useClaimPayout";
import { useClaimAssessment } from "../hooks/useClaimAssessment";
import Weather from "./Weather";
import WeatherBatchPage from "./WeatherBatchPage";
import type { WeatherViewFilters } from "./Weather";
import Stations from "./Stations";
import type { Page } from "../demo/types";
import type { CaseAction, ReviewCase } from "../demo/workflow";

type Props = { page: Page; selected: number | null; invalidId: boolean; navigate: (page: Page, id?: number) => void; requestKeys: Map<string, PendingWeatherRetry> };
type Denied = (error: AdminApiError) => void;
const QueryError = ({ error, retry }: { error: AdminApiError; retry: () => void }) => <section className="panel"><p role="alert">{error.message}</p><button className="secondary" onClick={retry}>다시 조회</button></section>;

// 확정 디자인을 담당하는 기존 화면 컴포넌트에는 서버에서 읽은 데이터와 콜백만 전달한다.
function useSelection(page: Page, selected: number | null, revision: number, onDenied: Denied) {
  const key = `${page}:${selected}:${revision}`;
  const [state,setState] = useState<{key:string;value:Selection;error:AdminApiError|null}>();
  useEffect(()=>{
    const controller=new AbortController();
    void loadSelection(page,selected,controller.signal).then(value=>{
      if(!controller.signal.aborted)setState({key,value,error:null});
    }).catch(failure=>{
      if(controller.signal.aborted)return;
      const error=failure instanceof AdminApiError?failure:new AdminApiError("상세 근거를 확인하지 못했어요.");
      if(error.status===401 || error.status===403)onDenied(error);
      setState({key,value:{},error});
    });
    return ()=>controller.abort();
  },[page,selected,key,onDenied]);
  return state?.key===key ? {value:state.value,error:state.error,loading:false} : {value:{},error:null,loading:true};
}

function ReviewDialog({ item, action, adminId, onDenied, close, saved, reload }: { item: ReviewCase; action: "REJECT" | "HOLD" | "RESUME" | "APPROVE"; adminId: number; onDenied: Denied; close: () => void; saved: (message: string) => void; reload: () => void }) {
  const [busy, setBusy] = useState(false), [error, setError] = useState("");
  const pending = useRef<AbortController | null>(null);
  // 이 확인 창에서 처리 요청을 한 번이라도 보냈는지. 응답이 유실돼도 같은 요청을 다시 보내지 않는다.
  const sent = useRef(false), stale = useRef(false);
  useEffect(() => () => pending.current?.abort(), []);
  const dismiss = () => { close(); if (stale.current) reload(); };
  async function confirm(reason: string) {
    if (pending.current || sent.current) return;
    const controller = new AbortController(); pending.current = controller; setBusy(true); setError("");
    let posted = false;
    try { if (action === "REJECT") { sent.current = true; await rejectAdminClaim(item.claim.id, reason, adminId, controller.signal, item.source?.claim.updatedAt); }
      else await reviewAdminClaim(item, action, reason, adminId, controller.signal, () => { posted = true; sent.current = true; });
      if (!controller.signal.aborted) saved(action === "APPROVE" ? "최종 승인이 저장됐어요. 보험금 이체는 서버가 시작하며, 지급 완료 여부는 보험금 지급 상태에서 확인해 주세요." : ""); }
    catch (failure) {
      if (controller.signal.aborted) return;
      const status = failure instanceof AdminApiError ? failure.status : null;
      stale.current = true;
      if (status === 401 || status === 403) { onDenied(failure as AdminApiError); return; }
      if (status === 409) { setError(action === "APPROVE"
        ? "접수 상태나 승인 근거가 변경됐어요. 창을 닫으면 최신 승인 근거를 다시 불러와요. 근거를 확인한 뒤 다시 검토해 주세요."
        : "접수 상태나 승인 근거가 변경됐어요. 닫은 뒤 새로고침해 주세요."); return; }
      if (action === "APPROVE" && posted && status !== 400) {
        // 승인 응답이 유실됐거나 서버 오류로 끝났다. 승인 POST를 반복하지 않고 서버의 실제 접수 상태를 먼저 확인한다.
        try {
          const detail = await getAdminClaim(item.claim.id, controller.signal);
          if (controller.signal.aborted) return;
          if (detail.claim.status === "APPROVED" || detail.claim.status === "PAID") {
            saved("응답을 받지 못했지만 서버에 최종 승인이 저장된 것을 확인했어요. 지급 완료 여부는 보험금 지급 상태에서 확인해 주세요.");
            return;
          }
          setError("서버에 승인이 저장되지 않은 것으로 확인됐어요. 창을 닫고 최신 상세를 확인한 뒤 필요하면 승인 검토를 다시 열어 주세요.");
        } catch (verifyFailure) {
          if (controller.signal.aborted) return;
          if (verifyFailure instanceof AdminApiError && (verifyFailure.status === 401 || verifyFailure.status === 403)) { onDenied(verifyFailure); return; }
          setError("승인 처리 결과를 확인하지 못했어요. 승인 요청을 다시 보내지 말고 창을 닫은 뒤 상세·이력·지급 상태를 새로고침해 확인해 주세요.");
        }
        return;
      }
      setError("처리 결과를 확인하지 못했어요. 닫은 뒤 상세·이력을 새로고침해서 확인해 주세요.");
    } finally { if (!controller.signal.aborted) { pending.current = null; setBusy(false); } }
  }
  return <DecisionDialog item={item} action={action} close={dismiss} confirm={reason => { void confirm(reason); }} busy={busy} error={error} live/>;
}
function RecordView({ records, selection, selectionMessage, onNotice, adminId, onDenied, refresh, refreshDetail, weatherFilters, weatherStationCode, onWeatherFiltersChange, listLoading, ...props }: Props & { records: WorkspaceRow[]; selection: Selection; selectionMessage?: ReactNode; weatherFilters: WeatherViewFilters; weatherStationCode: string; onWeatherFiltersChange: (value: WeatherViewFilters, stationCode: string) => void; listLoading: boolean; onNotice: (message:string)=>void; adminId: number; onDenied: Denied; refresh: () => void; refreshDetail: () => void }) {
  const freshIds=useDayCollection()?.value?.intake.result?.newClaimIds??[];
  const [decision, setDecision] = useState<{item:ReviewCase;action:"REJECT"|"HOLD"|"RESUME"|"APPROVE"} | null>(null);
  const rows = selection.contractRow ? [...records.filter(row=>row.id!==selection.contractRow!.id), selection.contractRow] : records;
  const cases = [...rows.flatMap(row => row.item ? [row.item] : row.related ?? []), ...(selection.related ?? [])];
  const uniqueCases = [...new Map(cases.map(item=>[item.claim.id,item])).values()];
  const items = selection.item ? [...uniqueCases.filter(item => item.claim.id !== selection.item!.claim.id), selection.item].sort((a,b) => b.claim.id-a.claim.id) : uniqueCases;
  const act = (item: ReviewCase, action: CaseAction) => {
    if ((action === "REJECT" || action === "HOLD" || action === "APPROVE") && item.stage === "REVIEWING" && !item.historyError && !item.detailError) setDecision({item,action});
    else if (action === "RESUME" && item.stage === "ON_HOLD" && !item.historyError && !item.detailError) setDecision({item,action});
    else onNotice("이 처리 기능은 아직 준비 중이에요. 저장된 상태는 변경되지 않았어요.");
  };
  const loadCatalog = useCallback((signal: AbortSignal)=>props.page === "weather" ? getWeatherStations(signal) : Promise.resolve([]), [props.page]);
  const catalog = useAdminQuery(loadCatalog, onDenied);
  const stations = catalog.status === "ready" ? catalog.data : [];
  const jobSource = selection.job?.source;
  const readAttempts = useCallback((signal: AbortSignal)=>jobSource ? loadWeatherAttempts(jobSource, signal) : Promise.resolve([]), [jobSource]);
  const readOriginal = useCallback((signal: AbortSignal)=>jobSource ? loadWeatherOriginal(jobSource, signal) : Promise.resolve(null), [jobSource]);
  const attempts = useAdminQuery(readAttempts, onDenied);
  const original = useAdminQuery(readOriginal, onDenied);
  // 선택한 접수의 은행 지급 상태. 심사·지급 상세를 보고 있을 때만 조회하고, 지급 완료를 확인하면 접수 상태·이력을 다시 읽는다.
  const payout = useClaimPayout(props.page === "claims" || props.page === "payments" ? selection.item : undefined, onDenied, refresh);
  // 위험지수 재요청·진행 확인. 심사 화면에서만 사용하고, 계산이 끝나면 선택한 접수 상세만 다시 읽는다(접수 상태는 바뀌지 않음).
  const assessment = useClaimAssessment(props.page === "claims" ? selection.item : undefined, adminId, onDenied, refreshDetail);
  let content: ReactNode;
  if (props.page === "contracts") content = <>{selectionMessage}<Contracts cases={items} contracts={rows.flatMap(row => row.contract ? [row.contract] : [])} errors={Object.fromEntries(rows.filter(row=>row.detailsError).map(row=>[row.id,row.detailsError!]))} selected={props.selected} navigate={props.navigate}/></>;
  else if (props.page === "customers" && props.selected !== null && selectionMessage) content = selectionMessage;
  else if (props.page === "customers") content = <Customers cases={items} profiles={records.flatMap(row => row.customer ? [row.customer] : [])} profile={selection.customer} customerContracts={selection.contracts} selected={props.selected} navigate={props.navigate}/>;
  else if (props.page === "weather") {
    const jobs = records.flatMap(row => row.job ? [row.job] : []);
    const selectedJob = selection.job ? { ...selection.job,
      attempts: attempts.status === "ready" ? attempts.data : [],
      attemptsLoading: attempts.status === "loading",
      attemptsError: attempts.status === "error" ? "수집 시도 이력을 확인하지 못했어요." : undefined,
      observationCount: original.status === "ready" ? original.data : null,
      collectionLoading: original.status === "loading",
      collectionError: original.status === "error" ? "저장 원본 정보를 확인하지 못했어요." : undefined,
    } : undefined;
    const named = (job: NonNullable<typeof selectedJob>) => ({...job, stationName: stations.find(station => station.stationCode === job.stationCode)?.name ?? job.stationCode});
    const actual = jobs.map(job=>({...job, stationName: stations.find(station=>station.stationCode===job.stationCode)?.name ?? job.stationCode}));
    content = <Weather filters={weatherFilters} listLoading={listLoading} onFiltersChange={value=>onWeatherFiltersChange(value, value.query===weatherFilters.query ? weatherStationCode : stations.find(station=>station.stationCode===value.query.trim() || station.name===value.query.trim())?.stationCode ?? "")} reloadAttempts={attempts.refresh} reloadOriginal={original.refresh} selectedJob={selectedJob ? named(selectedJob) : undefined} jobs={actual} selected={props.selected} navigate={props.navigate} retry={()=>{}} detailMessage={selectionMessage} retryContent={job => job.source ? <WeatherRetryAction job={job.source} adminId={adminId} requestKeys={props.requestKeys} onDenied={onDenied} onStarted={()=>onNotice("")} onSettled={message=>{onNotice(message);refresh();}}/> : null}/>;
  } else content = props.page === "payments" ? <Payments detailMessage={selectionMessage} cases={items} selected={props.selected} navigate={props.navigate} act={act} payout={payout}/> : <Reviews freshIds={freshIds} detailMessage={selectionMessage} cases={items} selected={props.selected} navigate={props.navigate} act={act} payout={payout} assessment={assessment}/>;
  return <>{content}{catalog.status === "error" && props.page === "weather" && <p role="alert">{catalog.error.message}</p>}
    {decision && decision.item === selection.item && <ReviewDialog key={decision.action} item={decision.item} action={decision.action} adminId={adminId} close={()=>setDecision(null)} onDenied={onDenied} reload={refresh} saved={message=>{setDecision(null);refresh();if(message)onNotice(message);}}/>}</>;
}
function Records(props: Props & { adminId: number; onDenied: Denied }) {
  const dayContext=useDayCollection();
  const connect=dayContext?.connect;useEffect(()=>props.page==="claims"?connect?.(props.adminId,props.onDenied):undefined,[connect,props.adminId,props.onDenied,props.page]);
  const day=dayContext?.value;
  const freshKey=props.page==="claims"&&day?.showNew&&day.intake.phase!=="idle"?(day.intake.result?.newClaimIds??[]).join(","):null;
  const [weather, setWeather] = useState(() => {
    const params = new URLSearchParams(window.location.search);
    const state = params.get("weatherState");
    return { stationCode: params.get("weatherStation") ?? "", view: { query: params.get("weatherSearch") ?? params.get("weatherStation") ?? "", date: params.get("weatherDate") ?? "", state: state === "FAILED" || state === "RUNNING" || state === "SUCCEEDED" ? state : "ALL" } as WeatherViewFilters };
  });
  const { stationCode, view } = weather;
  const load = useCallback((cursor: number | undefined, signal: AbortSignal) => freshKey!==null?loadClaimIds(freshKey?freshKey.split(",").map(Number):[],cursor,signal):loadAdminPage(props.page, cursor, signal, { stationCode, date: view.date, state: view.state === "ALL" ? "" : view.state, limit: 20 }), [props.page, stationCode, view.date, view.state,freshKey]);
  const query = useAdminCursorQuery(load, props.onDenied);
  function changeWeather(value: WeatherViewFilters, code: string) {
    const url = new URL(window.location.href);
    for (const [key, text] of Object.entries({ weatherStation: code, weatherDate: value.date, weatherState: value.state === "ALL" ? "" : value.state, weatherSearch: value.query })) {
      if (text) url.searchParams.set(key, text); else url.searchParams.delete(key);
    }
    window.history.replaceState(window.history.state, "", url.pathname + url.search + url.hash);
    setWeather({ stationCode: code, view: value });
  }
  const [revision, setRevision] = useState(0);
  const [notice,setNotice]=useState<{id:number|null;message:string}|null>(null);
  const selection = useSelection(props.page, props.selected, revision, props.onDenied);
  if (query.status === "loading" && props.page !== "weather") return <section className="panel" role="status">보험 서버에서 자료를 불러오는 중이에요.</section>;
  if (query.status === "error" && props.page !== "weather") return <QueryError error={query.error} retry={query.refresh}/>;
  const refreshSelection=()=>setRevision(value=>value+1);
  const selectionMessage=props.selected===null ? undefined : selection.loading ? <section className="panel" role="status">상세 근거를 불러오는 중이에요.</section> : selection.error ? <QueryError error={selection.error} retry={refreshSelection}/> : undefined;
  return <>{query.status === "error" && <QueryError error={query.error} retry={query.refresh}/>}<RecordView {...props} records={query.data?.items ?? []} weatherFilters={view} weatherStationCode={stationCode} onWeatherFiltersChange={changeWeather} listLoading={query.status === "loading"} selection={selection.value} selectionMessage={selectionMessage} onNotice={message=>setNotice({id:props.selected,message})} refresh={()=>{refreshSelection();query.refresh();}} refreshDetail={refreshSelection}/>
  {notice?.id===props.selected && notice.message && <p role="status">{notice.message}</p>}
  {query.status === "ready" && (query.moreError || query.data.hasMore) && <div className="table-footer">
    {query.moreError && <p role="alert">{query.moreError.message}</p>}
    {query.data.hasMore && <button className="secondary" disabled={query.loadingMore} onClick={()=>{void query.more();}}>{query.loadingMore ? "불러오는 중…" : query.moreError ? "다음 페이지 다시 조회" : "더 불러오기"}</button>}
  </div>}</>;
}
function Catalog({ onDenied }: { onDenied: Denied }) {
  const query = useAdminQuery(getWeatherStations, onDenied);
  if (query.status === "loading") return <section className="panel" role="status">관측소를 불러오는 중이에요.</section>;
  if (query.status === "error") return <QueryError error={query.error} retry={query.refresh}/>;
  return <Stations catalog={query.data}/>;
}
export default function AdminWorkspace(props: Props) {
  const access = useAdminQuery(getAdminIdentity), [denied, setDenied] = useState<AdminApiError | null>(null);
  const onDenied = useCallback((error: AdminApiError)=>setDenied(error), []);
  useDayAccessFailure(denied??access.error);
  if (props.invalidId) return <section className="panel" role="alert">주소의 조회 번호를 확인해 주세요.</section>;
  if (access.status === "loading") return <section className="panel" role="status">관리자 접근 상태를 확인하고 있어요.</section>;
  if (access.status === "error" || denied) return <section className="panel admin-access-error"><p role="alert">{denied?.message ?? access.error?.message}</p><button className="secondary" onClick={()=>{setDenied(null);access.refresh();}}>접근 상태 다시 확인</button></section>;
  return props.page === "stations" ? <Catalog onDenied={onDenied}/> : props.page === "weather" ? <WeatherBatchPage {...props} adminId={access.data.id} onDenied={onDenied}/> : <Records key={`${props.page}:${access.data.id}`} {...props} adminId={access.data.id} onDenied={onDenied}/>;
}
