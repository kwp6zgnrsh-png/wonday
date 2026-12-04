import {useEffect,useRef} from "react";
import type {FarmRole} from "../api/farmAuthApi";
import type {NotificationItem} from "../api/farmNotificationApi";
import type {FarmNotificationsActions} from "../hooks/useFarmNotifications";
const names:Record<string,string>={APPLICATION_RECEIVED:"새 지원 접수",SELECTED:"근무 선정",TERMS_CHANGED:"모집 조건 변경",NOT_SELECTED:"모집 마감 · 미선정",WORK_CANCELLED:"근무·작업 취소",EARLY_ENDED:"조기 종료",COMPLETED:"근무 완료"};
const at=(s:string)=>new Intl.DateTimeFormat("ko-KR",{timeZone:"Asia/Seoul",dateStyle:"medium",timeStyle:"short"}).format(new Date(s));
export default function FarmNotifications({actions:query,role,onOpen,onCheckSession,onClose}:{actions:FarmNotificationsActions;memberId:number;role:FarmRole;onOpen:(item:NotificationItem)=>void;onCheckSession:()=>void;onClose?:()=>void}){
 const heading=useRef<HTMLHeadingElement>(null),active=useRef(true),opening=useRef<number|null>(null);
 useEffect(()=>{active.current=true;const clear=()=>{opening.current=null;};window.addEventListener("blur",clear);window.addEventListener("pagehide",clear);return()=>{active.current=false;opening.current=null;window.removeEventListener("blur",clear);window.removeEventListener("pagehide",clear);};},[]);
 async function open(item:NotificationItem){const ticket=item.notificationId;opening.current=ticket;const ok=item.readAt!==null||await query.mark(ticket);if(ok&&active.current&&opening.current===ticket){opening.current=null;onOpen(item);}}
 return <section className="farm-applicant-alerts farm-notifications" aria-label={role==="EMPLOYER"?"고용주 지원 알림":"근로자 알림"}>
  {onClose&&<button type="button" className="text-button" onClick={onClose}>← 돌아가기</button>}<h2 ref={heading} tabIndex={-1}>{role==="EMPLOYER"?"이력서 알림":"지원·근무 알림"}</h2>
  <p>{role==="EMPLOYER"?"내 공고에 새로 들어온 지원 소식을 확인하세요.":"선정·조건 변경·근무 변경 소식을 확인하세요."}</p>
  <div className="farm-segmented" role="group" aria-label="알림 분류">{(["ALL","UNREAD"] as const).map(s=><button type="button" key={s} aria-pressed={query.status===s} disabled={query.busy} onClick={()=>query.setStatus(s)}>{s==="ALL"?"전체":"읽지 않음"}</button>)}</div>
  <p className="fine" role="status">읽지 않은 알림 {query.data.count??"—"}건</p>
  {query.loading&&<p role="status">로그인 상태와 알림을 확인하고 있어요.</p>}
  {!query.ready&&!query.loading&&!query.error&&<p role="status">창으로 돌아오면 로그인 상태와 알림을 다시 확인해요.</p>}
  {query.error&&<div role="alert"><p>{query.error.message}</p><button type="button" className="secondary" onClick={query.error.sessionChanged?onCheckSession:query.refresh}>{query.error.sessionChanged?"로그인 상태 확인":"알림 다시 조회"}</button>{query.error.code==="INVALID_CURSOR"&&<button type="button" onClick={query.first}>처음부터 조회</button>}</div>}
  {query.ready&&<>{query.data.pending.map(id=><div key={id} role="alert"><p>알림 {id}의 읽음 처리 결과가 미확정이에요.</p><button type="button" className="secondary" disabled={query.busy} onClick={()=>{void query.mark(id);}}>같은 알림 읽음 결과 확인</button></div>)}
   {!query.data.page?.items.length&&<p className="farm-empty">조건에 맞는 알림이 없어요.</p>}
   {query.data.page?.items.map(item=><button type="button" key={item.notificationId} className="farm-management-applicant" disabled={query.busy} onClick={()=>{void open(item);}}><span><strong>{item.title}</strong>{item.workerName&&<small>{item.workerName}</small>}<small>근무일 {item.workDate} · {names[item.kind]}</small><small>{at(item.occurredAt)} · {item.readAt?"읽음":"읽지 않음"}</small></span><span>상세 보기</span></button>)}
   <button type="button" className="secondary" disabled={query.busy} onClick={query.first}>처음부터 새로 조회</button>{query.data.page?.hasMore&&<button type="button" className="secondary" disabled={query.busy} onClick={query.next}>다음 페이지</button>}
  </>}
  <p className="fine">알림을 열 때 읽음 처리해요. 읽은 알림도 보관하며 알림 도입 전 기록은 소급 생성하지 않아요.</p>
 </section>;
}
