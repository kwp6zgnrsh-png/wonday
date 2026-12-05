import {useContext} from "react";
import {FarmFavoriteContext} from "../model/farmFavoriteContext";
import FarmIcon from "./FarmIcon";
export default function FarmFavoriteButton({title,selected,onClick,postingId,variant="list",interactionLocked=false}:{
 title:string;selected:boolean;onClick:()=>void;postingId?:number;variant?:"list"|"detail";interactionLocked?:boolean;
}){
 const manager=useContext(FarmFavoriteContext),server=manager!==null&&postingId!==undefined;
 const state=server?manager.states[postingId]:undefined,entry=server?manager.entries[postingId]:undefined;
 const known=!server||manager.ready&&!!state,chosen=server?state?.favorite??false:selected;
 const disabled=interactionLocked||server&&(!known||!state?.available||manager.busy||manager.statusLoading||!!manager.statusError||entry?.unresolved===true);
 const label=!known?"찜 상태 확인 중":entry?.unresolved?"찜 결과 확인 필요":!state?.available&&server?"공고 확인 필요":chosen?"찜 해제":"찜하기";
 return <button type="button" className={variant==="detail"?"farm-favorite-button":"farm-list-favorite"}
  aria-label={title+" "+label} aria-pressed={known?chosen:undefined} disabled={disabled}
  onClick={event=>{if(disabled)return;if(server){const button=event.currentTarget,heading=button.closest('[aria-label="서버 찜한 일자리"]')?.querySelector<HTMLElement>("h3");void manager.toggle(postingId,!chosen).then(result=>{if(result&&chosen&&heading?.isConnected&&(document.activeElement===button||document.activeElement===document.body))heading.focus();});}else onClick();}}>
  {variant==="detail"?<FarmIcon name="bookmark"/>:<svg viewBox="0 0 24 24" fill={chosen?"currentColor":"none"} stroke="currentColor" strokeWidth="1.7"
   strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8Z"/></svg>}
  <span>{label}</span>
 </button>;
}
