import { useState } from "react";
import sections from "../model/platformConsentSections.json";
import { platformDraftVersion } from "../model/platformConsentDraft";
export default function PlatformPrivacyConsent({ foreign = false }: { foreign?: boolean }) {
 const [showGuide,setShowGuide]=useState(false);
 const [page,setPage]=useState(0);
 const [enabled,setEnabled]=useState(false);
 const [open,setOpen]=useState(false);
 const [,setRead]=useState<number[]>([]);
 const [checks,setChecks]=useState<Record<string,boolean>>({});
 const allRequiredChecked = ["1-0","2-0","3-0",...(foreign?["4-0","4-1"]:[])].every(key=>checks[key]);
 const labels:Record<number,string[]>={1:["A. 개인정보 수집·이용에 동의합니다."],2:["B. 회사에서 플랫폼으로 개인정보 제공에 동의합니다."],3:["C. 플랫폼에서 회사로 개인정보 제공에 동의합니다."],4:foreign?["D-1. 외국인등록번호 수집·이용에 동의합니다.","D-2. 외국인등록번호 제3자 제공에 동의합니다."]:[],5:["E-1. [선택] 급여계좌 혜택 확인을 위한 수집·이용에 동의합니다.","E-2. [선택] 급여계좌 등록 정보 제공에 동의합니다."]};
 return <section className="platform-privacy-consent">
 <label className="check-row"><input type="checkbox" checked={enabled&&allRequiredChecked} onChange={()=>{setEnabled(true);setOpen(true);setShowGuide(true)}} />도농 연계 동의서 초안 확인</label>
 <p className="fine">검토용 초안의 선택을 보관합니다. 실제 계정 연동 동의는 MY에서 별도로 진행해 주세요.</p>
 {showGuide && <p className="privacy-consent-guide" role="status">아래 약관을 읽고, 하단의 이전·다음 버튼으로 페이지를 넘기며 각 동의 항목을 체크해 주세요.</p>}
 <button type="button" className="text-button" onClick={()=>setOpen(value=>!value)} aria-expanded={open}>개인정보 처리 동의서 자세히 보기</button>

 {open && <div className="privacy-consent-sections">{sections.map((section,index)=>index===page&&<article key={section.title}>

 <h4>{section.title}</h4>
 <div className="privacy-consent-scroll" ref={node=>{if(node&&node.scrollHeight<=node.clientHeight+12)setRead(previous=>previous.includes(index)?previous:[...previous,index])}} tabIndex={0} aria-label={section.title} onScroll={e=>{const box=e.currentTarget;if(box.scrollHeight-box.scrollTop-box.clientHeight<12)setRead(previous=>previous.includes(index)?previous:[...previous,index])}} dangerouslySetInnerHTML={{__html:section.html.replace(/<h2[^>]*>[\s\S]*?<\/h2>/, "")}} />
 {(labels[index]??[]).map((label,item)=>{const key=index+"-"+item;return <label className="check-row" key={key}><input type="checkbox" disabled={!enabled} checked={!!checks[key]} required={enabled&&index!==5} onChange={e=>setChecks(previous=>({...previous,[key]:e.target.checked}))} />{label}</label>})}

 </article>)}<nav className="privacy-consent-pager" aria-label="약관 항목 이동"><button type="button" disabled={page===0} onClick={()=>setPage(value=>value-1)} aria-label="이전 약관">← 이전</button><span aria-live="polite">{page+1} / {sections.length}</span><button type="button" disabled={page===sections.length-1} onClick={()=>setPage(value=>value+1)} aria-label="다음 약관">다음 →</button></nav></div>}
 {enabled&&!open&&<p role="status">자세히 보기를 열어 동의 항목을 확인해 주세요.</p>}
 {enabled && <button type="button" className="text-button" onClick={()=>{setEnabled(false);setChecks({});setShowGuide(false);setOpen(false)}}>초안 확인 선택 취소</button>}
 <input type="hidden" name="platformConsentDraft" value={JSON.stringify({version:platformDraftVersion,enabled,items:enabled?checks:{}})} />
 </section>;
}
