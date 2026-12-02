import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import sections from "../model/platformConsentSections.json";
import { platformDraftVersion } from "../model/platformConsentDraft";

function ConsentDocument({ onClose, host }: { onClose: () => void; host: HTMLElement }) {
 const [zoom,setZoom]=useState(100);
 const dialog=useRef<HTMLDivElement>(null);
 useEffect(()=>{
  const previous=document.activeElement as HTMLElement|null;
  dialog.current?.focus();
  return ()=>previous?.focus();
 },[]);
 return createPortal(<div ref={dialog} className="consent-document-viewer" role="dialog" aria-modal="true" aria-label="도농인력중개플랫폼 연계 동의 약관" tabIndex={-1} onKeyDown={event=>{
  if(event.key==="Escape"){event.stopPropagation();onClose();}
  if(event.key==="Tab"){
   const nodes=dialog.current?.querySelectorAll<HTMLButtonElement>('button:not(:disabled)');
   if(!nodes?.length)return;
   if(event.shiftKey && (document.activeElement===nodes[0]||document.activeElement===dialog.current)){event.preventDefault();nodes[nodes.length-1].focus();}
   else if(!event.shiftKey&&document.activeElement===nodes[nodes.length-1]){event.preventDefault();nodes[0].focus();}
  }
 }}>
  <header><div><small>개인정보 동의서</small><h2>도농인력중개플랫폼 연계 동의 약관</h2></div><button type="button" aria-label="동의서 닫기" onClick={onClose}>×</button></header>
  <div className="consent-document-toolbar"><span>전체 문서</span><div><button type="button" aria-label="문서 축소" disabled={zoom===100} onClick={()=>setZoom(value=>value-10)}>−</button><output aria-live="polite">{zoom}%</output><button type="button" aria-label="문서 확대" disabled={zoom===150} onClick={()=>setZoom(value=>value+10)}>＋</button></div></div>
  <div className="consent-document-scroll"><div className="consent-document-paper" style={{fontSize:14*zoom/100}}>{sections.map(section=><article key={section.title} dangerouslySetInnerHTML={{__html:section.html}} />)}</div></div>
  <footer><button type="button" className="primary" onClick={onClose}>확인하고 돌아가기</button></footer>
 </div>,host);
}

export default function PlatformPrivacyConsent({foreign=false}:{foreign?:boolean}){
 const [enabled,setEnabled]=useState(false),[open,setOpen]=useState(false);
 const [checks,setChecks]=useState<Record<string,boolean>>({});
 const anchor=useRef<HTMLElement>(null);
 const allKeys=["1-0","2-0","3-0",...(foreign?["4-0","4-1"]:[]),"5-0","5-1"];
 const labels:Record<number,string[]>={1:["A. 개인정보 수집·이용에 동의합니다."],2:["B. 회사에서 플랫폼으로 개인정보 제공에 동의합니다."],3:["C. 플랫폼에서 회사로 개인정보 제공에 동의합니다."],4:foreign?["D-1. 외국인등록번호 수집·이용에 동의합니다.","D-2. 외국인등록번호 제3자 제공에 동의합니다."]:[],5:["E-1. [선택] 급여계좌 혜택 확인을 위한 수집·이용에 동의합니다.","E-2. [선택] 급여계좌 등록 정보 제공에 동의합니다."]};
 const [host,setHost]=useState<HTMLElement|null>(null);
 const openDocument=()=>{setHost(anchor.current?.closest<HTMLElement>(".phone")??null);setOpen(true);};
 return <section ref={anchor} className="platform-privacy-consent">
  <label className="check-row"><input type="checkbox" checked={enabled&&allKeys.every(key=>checks[key])} onChange={event=>{const selected=event.target.checked;setEnabled(selected);setChecks(Object.fromEntries(allKeys.map(key=>[key,selected])));}}/>도농인력중개플랫폼 연계 동의 약관</label>
  <button type="button" className="text-button" aria-expanded={open} onClick={openDocument}>개인정보 처리 동의서 자세히 보기</button>
  {open&&host&&<ConsentDocument host={host} onClose={()=>setOpen(false)}/>}
  {enabled&&<div className="consent-inline-choices"><p className="fine">전체 선택에는 선택 항목 E-1·E-2도 포함됩니다. 항목별로 선택을 변경할 수 있어요.</p>{Object.entries(labels).flatMap(([page,items])=>items.map((label,index)=>{const key=page+"-"+index;return <label className="check-row" key={key}><input type="checkbox" checked={!!checks[key]} onChange={event=>setChecks(previous=>({...previous,[key]:event.target.checked}))}/>{label}</label>}))}<button type="button" className="text-button" onClick={()=>{setEnabled(false);setChecks({})}}>초안 확인 선택 취소</button></div>}
  <input type="hidden" name="platformConsentDraft" value={JSON.stringify({version:platformDraftVersion,enabled,items:enabled?checks:{}})}/>
 </section>;
}
