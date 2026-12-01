import { useCallback, useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminIdentity } from "../api/adminClaimApi";
import { getWeatherStations } from "../api/adminWeatherApi";
import type { PendingWeatherRetry } from "../api/adminWeatherApi";
import { loadAdminPage, loadSelection, rejectAdminClaim } from "../api/adminWorkspaceApi";
import type { WorkspaceRow, Selection } from "../api/adminWorkspaceApi";
import { useAdminCursorQuery, useAdminQuery } from "../hooks/useAdminQuery";
import { Contracts, Customers, Reviews, Payments, DecisionDialog } from "./CustomerOperations";
import WeatherRetryAction from "../components/WeatherRetryAction";
import Weather from "./Weather";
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

function RejectDialog({ item, adminId, onDenied, close, saved }: { item: ReviewCase; adminId: number; onDenied: Denied; close: () => void; saved: () => void }) {
  const [busy, setBusy] = useState(false), [error, setError] = useState("");
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);
  async function confirm(reason: string) {
    if (pending.current) return;
    const controller = new AbortController(); pending.current = controller; setBusy(true); setError("");
    try { await rejectAdminClaim(item.claim.id, reason, adminId, controller.signal); if (!controller.signal.aborted) saved(); }
    catch (failure) {
      if (controller.signal.aborted) return;
      if (failure instanceof AdminApiError && (failure.status === 401 || failure.status === 403)) onDenied(failure);
      else setError(failure instanceof AdminApiError && failure.status === 409 ? "접수 상태가 변경됐어요. 닫은 뒤 새로고침해 주세요." : "반려 결과를 확인하지 못했어요. 닫은 뒤 상세·이력을 새로고침해서 확인해 주세요.");
    } finally { if (!controller.signal.aborted) { pending.current = null; setBusy(false); } }
  }
  return <DecisionDialog item={item} action="REJECT" close={close} confirm={reason => { void confirm(reason); }} busy={busy} error={error} live/>;
}
function RecordView({ records, selection, selectionMessage, onNotice, adminId, onDenied, refresh, ...props }: Props & { records: WorkspaceRow[]; selection: Selection; selectionMessage?: ReactNode; onNotice: (message:string)=>void; adminId: number; onDenied: Denied; refresh: () => void }) {
  const [decision, setDecision] = useState<ReviewCase | null>(null);
  const cases = selection.related ?? records.flatMap(row => row.item ? [row.item] : row.related ?? []);
  const items = selection.item ? [...cases.filter(item => item.claim.id !== selection.item!.claim.id), selection.item].sort((a,b) => b.claim.id-a.claim.id) : cases;
  const act = (item: ReviewCase, action: CaseAction) => {
    if (action === "REJECT" && item.stage === "REVIEWING") setDecision(item);
    else onNotice("이 처리 기능은 아직 준비 중이에요. 저장된 상태는 변경되지 않았어요.");
  };
  const loadCatalog = useCallback((signal: AbortSignal)=>props.page === "weather" ? getWeatherStations(signal) : Promise.resolve([]), [props.page]);
  const catalog = useAdminQuery(loadCatalog, onDenied);
  const stations = catalog.status === "ready" ? catalog.data : [];
  let content: ReactNode;
  if (props.page === "contracts") content = <Contracts cases={items} contracts={records.flatMap(row => row.contract ? [row.contract] : [])} selected={props.selected} navigate={props.navigate}/>;
  else if (props.page === "customers" && props.selected !== null && selectionMessage) content = selectionMessage;
  else if (props.page === "customers") content = <Customers cases={items} profiles={records.flatMap(row => row.customer ? [row.customer] : [])} profile={selection.customer} customerContracts={selection.contracts} selected={props.selected} navigate={props.navigate}/>;
  else if (props.page === "weather") {
    const jobs = records.flatMap(row => row.job ? [row.job] : []);
    const selectedJob = selection.job;
    const actual = (selectedJob ? [...jobs.filter(job => job.id !== selectedJob.id), selectedJob] : jobs).map(job => ({...job, stationName: stations.find(station => station.stationCode === job.stationCode)?.name ?? job.stationCode}));
    content = <Weather jobs={actual} selected={props.selected} navigate={props.navigate} retry={()=>{}} detailMessage={selectionMessage} retryContent={job => job.source ? <WeatherRetryAction job={job.source} adminId={adminId} requestKeys={props.requestKeys} onDenied={onDenied} onStarted={()=>onNotice("")} onSettled={message=>{onNotice(message);refresh();}}/> : null}/>;
  } else content = props.page === "payments" ? <Payments detailMessage={selectionMessage} cases={items} selected={props.selected} navigate={props.navigate} act={act}/> : <Reviews detailMessage={selectionMessage} cases={items} selected={props.selected} navigate={props.navigate} act={act}/>;
  return <>{content}{catalog.status === "error" && props.page === "weather" && <p role="alert">{catalog.error.message}</p>}
    {decision && decision === selection.item && <RejectDialog item={decision} adminId={adminId} close={()=>setDecision(null)} onDenied={onDenied} saved={()=>{setDecision(null);refresh();}}/>}</>;
}
function Records(props: Props & { adminId: number; onDenied: Denied }) {
  const load = useCallback((cursor: number | undefined, signal: AbortSignal) => loadAdminPage(props.page, cursor, signal), [props.page]);
  const query = useAdminCursorQuery(load, props.onDenied);
  const [revision, setRevision] = useState(0);
  const [notice,setNotice]=useState<{id:number|null;message:string}|null>(null);
  const selection = useSelection(props.page, props.selected, revision, props.onDenied);
  if (query.status === "loading") return <section className="panel" role="status">보험 서버에서 자료를 불러오는 중이에요.</section>;
  if (query.status === "error") return <QueryError error={query.error} retry={query.refresh}/>;
  const refreshSelection=()=>setRevision(value=>value+1);
  const selectionMessage=props.selected===null ? undefined : selection.loading ? <section className="panel" role="status">상세 근거를 불러오는 중이에요.</section> : selection.error ? <QueryError error={selection.error} retry={refreshSelection}/> : undefined;
  return <><RecordView {...props} records={query.data.items} selection={selection.value} selectionMessage={selectionMessage} onNotice={message=>setNotice({id:props.selected,message})} refresh={()=>{refreshSelection();query.refresh();}}/>
  {notice?.id===props.selected && notice.message && <p role="status">{notice.message}</p>}
  <div className="table-footer"><span>불러온 {props.page === "contracts" ? "계약" : props.page === "customers" ? "고객" : props.page === "weather" ? "수집 작업" : "접수"} {query.data.items.length}건 · 검색·상태 필터는 불러온 목록 기준</span>
    <button className="secondary small" onClick={()=>{refreshSelection();query.refresh();}}>새로고침</button>
    {query.moreError && <p role="alert">{query.moreError.message}</p>}
    {query.data.hasMore && <button className="secondary" disabled={query.loadingMore} onClick={()=>{void query.more();}}>{query.loadingMore ? "불러오는 중…" : query.moreError ? "다음 페이지 다시 조회" : "더 불러오기"}</button>}
  </div></>;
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
  if (props.invalidId) return <section className="panel" role="alert">주소의 조회 번호를 확인해 주세요.</section>;
  if (access.status === "loading") return <section className="panel" role="status">관리자 접근 상태를 확인하고 있어요.</section>;
  if (access.status === "error" || denied) return <section className="panel admin-access-error"><p role="alert">{denied?.message ?? access.error?.message}</p><button className="secondary" onClick={()=>{setDenied(null);access.refresh();}}>접근 상태 다시 확인</button></section>;
  return props.page === "stations" ? <Catalog onDenied={onDenied}/> : <Records key={`${props.page}:${access.data.id}`} {...props} adminId={access.data.id} onDenied={onDenied}/>;
}
