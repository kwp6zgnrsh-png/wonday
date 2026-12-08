import publishedConsent from "../../../../../insurance-api/src/main/resources/platform-consent/farm-platform-v1.json";
import ConsentText from './ConsentText'
import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import sections from "../model/platformConsentSections.json";
import { platformDraftVersion } from "../model/platformConsentDraft";

export function ConsentDocument({ onClose, host, onRead, onAgree, document: consentDocument, publishedDocument, foreign = false, initialChoices = {}, onChoicesChange, mode = "consent" }: { mode?: "consent" | "read"; onClose: () => void; host: HTMLElement; onRead?: () => void; onAgree?: (choices: Record<string,boolean>) => void; document?: { title: string; text: string; version: string }; foreign?: boolean; initialChoices?: Record<string,boolean>; onChoicesChange?: (choices: Record<string,boolean>) => void; publishedDocument?: { version: string; title: string; text: string } }) {
 const readOnly = mode === "read";
 const [zoom,setZoom]=useState(100);
 const [choices,setChoices]=useState<Record<string,boolean>>(initialChoices);
 const [sectionError,setSectionError]=useState("");
 const documentSections=consentDocument ? consentDocument.text.split(/\n(?=\s*(?:\d+[.)]\s|제\s*\d+\s*[장조]))/).filter(text=>text.trim()).map((text,index)=>({title:text.split('\n')[0]||`항목 ${index+1}`,text,html:""})) : sections.map(section=>({...section,text:""}));
 const choicePattern=/<p><strong>□\s*동의함\s*□\s*동의하지 않음\s*—\s*([\s\S]*?)<\/strong><\/p>/g;
 const sectionChoices=documentSections.map(section=>consentDocument ? [section.title] : [...section.html.matchAll(choicePattern)].map(match=>match[1]));
 const requiredChoice=(title:string)=>!title.includes("[선택]")&&(!title.startsWith("D-")||foreign);
 const choiceBox=(title:string,key:string)=><fieldset className="consent-choice-box" data-consent-choice={key} key={key}>
  <legend>{title}</legend><div className="consent-choice-options">{[true,false].map(accepted=><label key={String(accepted)}><input type="radio" name={`consent-choice-${key}`} aria-label={`${title} ${accepted?"동의함":"동의하지 않음"}`} checked={choices[key]===accepted} onChange={()=>{const next={...choices,[key]:accepted};setChoices(next);onChoicesChange?.(next);setSectionError("");}}/>{accepted?"동의함":"동의하지 않음"}</label>)}</div>
 </fieldset>;
 const requestClose=onClose;
 const finish=()=>{
  if(readOnly){onClose();return;}
  const missing=sectionChoices.flatMap((titles,index)=>titles.map((title,item)=>({title,key:`${index}-${item}`}))).find(item=>requiredChoice(item.title) ? choices[item.key]!==true : item.title.includes("[선택]")&&choices[item.key]===undefined);
  if(missing){setSectionError(missing.title.includes("[선택]") ? "선택 항목의 동의 여부를 골라 주세요. 동의하지 않아도 진행할 수 있어요." : "필수 항목의 동의함을 모두 선택해 주세요.");const target=dialog.current?.querySelector<HTMLElement>(`[data-consent-choice="${missing.key}"]`);target?.scrollIntoView?.({block:"center",behavior:"smooth"});target?.querySelector<HTMLInputElement>('input')?.focus({preventScroll:true});return;}
  setSectionError("");onRead?.();if(onAgree)onAgree(choices);else onClose();
 };
 const dialog=useRef<HTMLDivElement>(null);
 useEffect(()=>{
  const previous=document.activeElement as HTMLElement|null;
  dialog.current?.focus();
  return ()=>previous?.focus();
 },[]);
 return createPortal(<div ref={dialog} className="consent-document-viewer" role="dialog" aria-modal="true" aria-label="도농인력중개플랫폼 연계 동의 약관" tabIndex={-1} onKeyDown={event=>{
  if(event.key==="Escape"){event.stopPropagation();requestClose();}
  if(event.key==="Tab"){
   const nodes=dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), [tabindex="0"]');
   if(!nodes?.length)return;
   if(event.shiftKey && (document.activeElement===nodes[0]||document.activeElement===dialog.current)){event.preventDefault();nodes[nodes.length-1].focus();}
   else if(!event.shiftKey&&document.activeElement===nodes[nodes.length-1]){event.preventDefault();nodes[0].focus();}
  }
 }}>
  <header><div><small>{publishedDocument?.version ?? consentDocument?.version ?? "검토용 초안"}</small><h2>{consentDocument?.title ?? "도농인력중개플랫폼 연계 동의 약관"}</h2></div><button type="button" aria-label="동의서 닫기" onClick={requestClose}>×</button></header>
  <div className="consent-document-toolbar"><span>전체 문서</span><div><button type="button" aria-label="문서 축소" disabled={zoom===100} onClick={()=>setZoom(value=>value-10)}>−</button><output aria-live="polite">{zoom}%</output><button type="button" aria-label="문서 확대" disabled={zoom===150} onClick={()=>setZoom(value=>value+10)}>＋</button></div></div>
  <div className="consent-document-scroll" tabIndex={0} aria-label="약관 전체 문서"><div className="consent-document-paper" style={{fontSize:14*zoom/100}}>{publishedDocument && <article className="consent-document-section"><h3>{publishedDocument.title}</h3><ConsentText text={publishedDocument.text}/></article>}{documentSections.map((section,index)=><article className="consent-document-section" data-consent-section={index} key={section.title}>
   {consentDocument ? <><ConsentText text={section.text}/>{!readOnly&&choiceBox(section.title,`${index}-0`)}</> : section.html.split(choicePattern).map((part,partIndex)=>partIndex%2 ? !readOnly&&choiceBox(part,`${index}-${(partIndex-1)/2}`) : <div key={partIndex} dangerouslySetInnerHTML={{__html:part}}/>)}
  </article>)}</div></div>
  <footer>{!readOnly&&sectionError&&<p role="alert">{sectionError}</p>}<button type="button" className="primary" onClick={finish}>{readOnly?"닫기":"동의하기"}</button></footer>
 </div>,host);
}

export default function PlatformPrivacyConsent({ foreign = false, linkOnSignup = false }: { foreign?: boolean; linkOnSignup?: boolean }) {
 const [enabled,setEnabled]=useState(false);
 const [confirmed,setConfirmed]=useState(false);
 const [open,setOpen]=useState(false);
 const [checks,setChecks]=useState<Record<string,boolean>>({});
 const [host,setHost]=useState<HTMLElement|null>(null);
 const anchor=useRef<HTMLElement>(null);
 return <section ref={anchor} className="platform-privacy-consent">
  <label className="check-row"><input type="checkbox" aria-haspopup="dialog" aria-expanded={open} checked={confirmed} onChange={()=>{
   if(confirmed){setConfirmed(false);setEnabled(false);return;}
   setHost(anchor.current?.closest<HTMLElement>(".phone")??null);setOpen(true);
  }}/>도농인력중개플랫폼 연계 동의 약관</label>
  {open&&host&&<ConsentDocument host={host} publishedDocument={linkOnSignup ? publishedConsent : undefined} foreign={foreign} initialChoices={checks} onChoicesChange={next=>{setChecks(next);setConfirmed(false);setEnabled(false);}} onAgree={next=>{setChecks(next);setEnabled(true);setConfirmed(true);setOpen(false);}} onClose={()=>setOpen(false)}/>}
  {linkOnSignup && <><input type="hidden" name="platformConsentAccepted" value={enabled && confirmed ? "true" : "false"}/><input type="hidden" name="platformConsentVersion" value={publishedConsent.version}/></>}
  <input type="hidden" name="platformConsentDraft" value={JSON.stringify({version:platformDraftVersion,enabled,items:enabled&&confirmed?checks:{}})}/>
 </section>;
}
