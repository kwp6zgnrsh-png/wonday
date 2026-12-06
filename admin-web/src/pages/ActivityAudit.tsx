import {useState} from 'react';
import ActivityLogs from './ActivityLogs';
import {koreaDate} from '../api/activityMonitorApi';
import {useActivityMonitor} from '../hooks/useActivityMonitor';
import type {Page} from '../demo/types';

/** Private audit retains actor/date-range filters; the server independently enforces access. */
export default function ActivityAudit({navigate}:{navigate:(page:Page,id?:number)=>void}){
 const [filters]=useState(()=>({date:koreaDate(),level:'ALL' as const,service:'ALL' as const,q:'',hour:null}));
 const access=useActivityMonitor(filters,null,true);
 const back=<a className="secondary" href="#activity">활동 모니터로 돌아가기</a>;
 if(access.error?.status===401||access.error?.status===403||access.data&&!access.data.privateDetails)
  return <section className="panel admin-access-error"><p role="alert">담당자별 감사 이력은 일반 관리자만 조회할 수 있어요.</p>{back}</section>;
 if(!access.data)return <section className="panel"><p role={access.error?'alert':'status'}>{access.error?.message??'감사 이력 조회 권한을 확인하고 있어요.'}</p>{access.error&&<button className="secondary" onClick={access.refresh}>접근 상태 다시 확인</button>}{back}</section>;
 return <div><p>{back}</p><ActivityLogs navigate={navigate}/></div>;
}
