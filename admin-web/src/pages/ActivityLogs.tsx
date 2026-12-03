import { useCallback, useState } from "react";
import type { FormEvent } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAdminIdentity } from "../api/adminClaimApi";
import { getActivityLogs } from "../api/adminActivityApi";
import type { ActivityFilters } from "../api/adminActivityApi";
import { useAdminQuery } from "../hooks/useAdminQuery";
import { Badge, Empty } from "../components/ui";
import { claimTime } from "../lib/claimPresentation";
import type { Page } from "../demo/types";
import "./ActivityLogs.css";
const defaults:ActivityFilters={scope:"ALL",targetId:"",actorId:"",fromDate:"",toDate:""};
const actions:Record<string,string>={AUTO_RECEIVED:"자동 접수",REJECT:"반려",HOLD:"보류",RESUME:"심사 재개",APPROVE:"승인",APPROVED:"승인",PAY:"지급",PAID:"지급 완료",RESUBMIT:"서류 보완 재접수",WEATHER_COLLECT:"기상 수집",WEATHER_RETRY:"기상 재시도",WEATHER_STATION_SELECTED:"관측소 선택"};
const status=(value:string|null)=>value===null?"—":({REVIEWING:"심사 중",ON_HOLD:"심사 보류",APPROVED:"승인 · 지급 대기",REJECTED:"반려",PAID:"지급 완료",RUNNING:"수집 중",SUCCEEDED:"수집 완료",FAILED:"수집 실패"}[value]??value);
type Props={navigate:(page:Page,id?:number)=>void};
function Results({filters,onDenied,navigate}:{filters:ActivityFilters;onDenied:(error:AdminApiError)=>void}&Props){
  const [cursors,setCursors]=useState<(string|null)[]>([null]);
  const cursor=cursors[cursors.length-1];
  const load=useCallback((signal:AbortSignal)=>getActivityLogs(filters,cursor,signal),[filters,cursor]);
  const query=useAdminQuery(load,onDenied);
  if(query.status==="loading")return <section className="panel" role="status">활동 로그를 불러오는 중이에요.</section>;
  if(query.status==="error")return <section className="panel"><p role="alert">{query.error.message}</p><button className="secondary" onClick={query.refresh}>다시 조회</button>{cursors.length>1&&<nav className="activity-pagination" aria-label="활동 로그 페이지"><button className="secondary" onClick={()=>setCursors(previous=>previous.slice(0,-1))}>이전</button><span>{cursors.length}페이지 조회 실패</span></nav>}</section>;
  return <section className="panel activity-results" aria-label="활동 로그 목록"><div className="activity-results-heading"><h2>활동 기록 <small>{query.data.items.length}건</small></h2><button className="secondary small" onClick={query.refresh}>로그 새로고침</button></div>
    {!query.data.items.length?<Empty title="조회된 활동 로그가 없어요" description="조회 조건을 바꾸거나 작업 처리 후 다시 확인해 주세요."/>:<div className="table-scroll"><table><thead><tr>{["처리 시각 · GMT+9","구분 / 작업","담당자","대상","상태 변경","사유 / 결과"].map(label=><th key={label} scope="col">{label}</th>)}</tr></thead><tbody>{query.data.items.map(row=><tr key={row.id}>
      <td><time dateTime={row.occurredAt}>{claimTime(row.occurredAt)}</time>{row.finishedAt&&<small>완료 {claimTime(row.finishedAt)}</small>}</td>
      <td><Badge tone={row.scope==="CLAIM"?"blue":"neutral"}>{row.scope==="CLAIM"?"접수 처리":"기상 수집"}</Badge><strong>{actions[row.action]??row.action}</strong></td>
      <td>{row.actorName}{row.actorId!==null&&<small>회원 #{row.actorId}</small>}</td>
      <td><button className="table-link" onClick={()=>navigate(row.scope==="CLAIM"?"claims":"weather",row.targetId)}>{row.scope==="CLAIM"?"접수":"수집 작업"} #{row.targetId}</button>{row.contractId!==null&&<small><button className="table-link" onClick={()=>navigate("contracts",row.contractId!)}>계약 #{row.contractId}</button></small>}{row.scope==="WEATHER"&&<small>{row.targetLabel}</small>}</td>
      <td>{row.fromStatus!==null?<>{status(row.fromStatus)} <span aria-label="에서">→</span> </>:null}{status(row.toStatus)}</td>
      <td><Badge tone={row.outcome==="FAILED"?"red":row.outcome==="RUNNING"?"blue":"green"}>{row.outcome==="FAILED"?"실패":row.outcome==="RUNNING"?"진행 중":"처리 완료"}</Badge>{row.reason&&<p>{row.reason}</p>}</td>
    </tr>)}</tbody></table></div>}
    <nav className="activity-pagination" aria-label="활동 로그 페이지"><button className="secondary" disabled={cursors.length===1} onClick={()=>setCursors(previous=>previous.slice(0,-1))}>이전</button><span>{cursors.length}페이지</span><button className="secondary" disabled={!query.data.hasMore} onClick={()=>{if(query.data.nextCursor)setCursors(previous=>[...previous,query.data.nextCursor]);}}>다음</button></nav>
  </section>;
}
export default function ActivityLogs({navigate}:Props){
  const access=useAdminQuery(getAdminIdentity);
  const [denied,setDenied]=useState<AdminApiError|null>(null);
  const onDenied=useCallback((error:AdminApiError)=>setDenied(error),[]);
  const [filters,setFilters]=useState<ActivityFilters>(defaults);
  const [revision,setRevision]=useState(0);
  function submit(event:FormEvent<HTMLFormElement>){event.preventDefault();const data=new FormData(event.currentTarget);setFilters({scope:String(data.get("scope")) as ActivityFilters["scope"],targetId:String(data.get("targetId")??"").trim(),actorId:String(data.get("actorId")??"").trim(),fromDate:String(data.get("fromDate")??""),toDate:String(data.get("toDate")??"")});setRevision(value=>value+1);}
  if(access.status==="loading")return <section className="panel" role="status">관리자 접근 상태를 확인하고 있어요.</section>;
  if(access.status==="error"||denied)return <section className="panel admin-access-error"><p role="alert">{denied?.message??access.error?.message}</p><button className="secondary" onClick={()=>{setDenied(null);access.refresh();}}>접근 상태 다시 확인</button></section>;
  return <div className="activity-log-page"><form key={revision} className="panel activity-filters" aria-label="활동 로그 조회 조건" onSubmit={submit}>
    <label>구분<select name="scope" defaultValue={filters.scope}><option value="ALL">전체</option><option value="CLAIM">접수 처리</option><option value="WEATHER">기상 수집</option></select></label>
    <label>시작일<input name="fromDate" type="date" defaultValue={filters.fromDate}/></label><label>종료일<input name="toDate" type="date" defaultValue={filters.toDate}/></label>
    <label>대상 번호<input name="targetId" defaultValue={filters.targetId} inputMode="numeric" pattern="[1-9][0-9]*" placeholder="접수 또는 수집 작업 번호"/></label>
    <label>담당자 번호<input name="actorId" defaultValue={filters.actorId} inputMode="numeric" pattern="[1-9][0-9]*" placeholder="전체 담당자"/></label>
    <button className="primary">조회</button><button className="secondary" type="button" onClick={()=>{setFilters(defaults);setRevision(value=>value+1);}}>초기화</button>
  </form><Results key={access.data.id+":"+revision} filters={filters} onDenied={onDenied} navigate={navigate}/></div>;
}
