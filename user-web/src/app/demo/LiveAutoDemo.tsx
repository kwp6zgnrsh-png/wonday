import { useEffect, useRef, useState } from "react";
import { demoAppProgress, liveDemoSteps, previousDemoPlan } from "./liveDemoSteps";
import type { DemoApp } from "./liveDemoSteps";
import { demoFrameReady, isDemoDestination, queryDemoElements } from "./liveDemoDom";
import type { DemoDestination } from "./liveDemoDom";
import "./LiveAutoDemo.css";
import { playbackDelay } from "./demoPlayback";

function visible(element:HTMLElement) {return element.getClientRects().length>0&&!element.closest('[hidden],details:not([open]) > :not(summary)');}
function find(doc:Document,selector:string,text?:string) {
  return queryDemoElements(doc,selector).find(el=>visible(el)&&(!text||(el.textContent??"").replace(/\s+/g," ").trim().includes(text))&&!(el as HTMLButtonElement).disabled);
}
function enter(element:HTMLElement,value:string) {
  const win=element.ownerDocument.defaultView!;
  const proto=element.tagName==="SELECT"?win.HTMLSelectElement.prototype:element.tagName==="TEXTAREA"?win.HTMLTextAreaElement.prototype:win.HTMLInputElement.prototype;
  Object.getOwnPropertyDescriptor(proto,"value")?.set?.call(element,value);
  element.dispatchEvent(new win.Event("input",{bubbles:true}));
  element.dispatchEvent(new win.Event("change",{bubbles:true}));
}
export default function LiveAutoDemo({onClose,onNavigate}:{onClose:()=>void;onNavigate?:(destination:DemoDestination)=>void}) {
  const frame=useRef<HTMLIFrameElement>(null), root=useRef<HTMLDivElement>(null), launch=useRef(document.activeElement as HTMLElement|null);
  const [index,setIndex]=useState(0),[running,setRunning]=useState(true),[speed,setSpeed]=useState(2);
  const [session,setSession]=useState(0),[error,setError]=useState(""),[done,setDone]=useState(false);
  const [cursor,setCursor]=useState({x:-100,y:-100}),[pulse,setPulse]=useState(false);
  const [restoreTarget,setRestoreTarget]=useState<number|null>(null);
  const [entryApp,setEntryApp]=useState<DemoApp>("farm"),[entryPending,setEntryPending]=useState(false);
  const steps=liveDemoSteps("automatic"),step=steps[index];
  const previousPlan=previousDemoPlan(steps,index);
  const frameSource=`${location.pathname}?autoDemoFrame=1&demoRole=EMPLOYER&demoStart=farm&run=0`;
  const [retry,setRetry]=useState(0);
  const playback=useRef({running:true,speed:2});
  useEffect(()=>{playback.current={running,speed};},[running,speed]);
  const performed=useRef<{index:number;session:number}|null>(null);
  const nextRequested=useRef(false);
  const scrollCheckpoints=useRef(new Map<number,{element:HTMLElement;top:number;left:number}[]>());
  const navigate=useRef(onNavigate);
  useEffect(()=>{navigate.current=onNavigate;},[onNavigate]);
  useEffect(()=>{
    const previous=launch.current;const prior=document.body.style.overflow;document.body.style.overflow="hidden";
    const siblings=[...(root.current?.parentElement?.children??[])].filter(element=>element!==root.current) as HTMLElement[];
    const inert=siblings.map(element=>element.inert);siblings.forEach(element=>{element.inert=true;});
    const key=(event:KeyboardEvent)=>{if(event.key==="Escape")onClose();};window.addEventListener("keydown",key);root.current?.focus();
    const receive=(event:MessageEvent)=>{
      if(event.origin!==location.origin||event.source!==frame.current?.contentWindow)return;
      if(event.data?.type==="wonday-demo-close")onClose();
      if(event.data?.type==="wonday-demo-exit"&&isDemoDestination(event.data.destination)){
        if(navigate.current)navigate.current(event.data.destination);else onClose();
      }
    };
    window.addEventListener("message",receive);
    return()=>{siblings.forEach((element,i)=>{element.inert=inert[i];});document.body.style.overflow=prior;window.removeEventListener("keydown",key);window.removeEventListener("message",receive);previous?.focus();};
  },[onClose]);
  useEffect(()=>{
    if(done)return;
    const controller=new AbortController(),signal=controller.signal;
    const restoring=restoreTarget!==null;
    const pace=restoring?30:1;
    const delay=(ms:number,signal:AbortSignal)=>playbackDelay(restoring?0:ms,signal,()=>({running:playback.current.running,speed:nextRequested.current?30:playback.current.speed}));
    async function ready(){
      for(let attempt=0;attempt<100;attempt++){
        if(demoFrameReady(frame.current?.contentDocument,session))return;
        await playbackDelay(100,signal,()=>({running:playback.current.running,speed:1}));
      }
      throw new Error("시연 화면이 아직 준비되지 않았어요. 다시 시도해 주세요.");
    }
    async function run(){
      setPulse(false);
      if(entryPending){
        await ready();
        frame.current?.contentWindow?.postMessage({type:"wonday-demo-navigate",destination:entryApp==="insurance"?"insurance":"banking"},location.origin);
        await delay(1000,signal);setEntryPending(false);return;
      }
      const advance=()=>{const stop=nextRequested.current;nextRequested.current=false;if(restoreTarget===index){setRestoreTarget(null);setRunning(false);}else if(index>=steps.length-1){setDone(true);setRunning(false);}else{setIndex(i=>i+1);if(stop)setRunning(false);}};
      if(restoring && index!==restoreTarget && !step.destination && !step.data && !step.role && (step.action==="view" || step.action==="scroll")){advance();return;}
      if(performed.current?.index===index&&performed.current.session===session){await delay(900/pace,signal);if(!signal.aborted)advance();return;}
      await delay(300/pace,signal);
      await ready();
      if(step.role){
        const doc=frame.current?.contentDocument;
        if(doc)doc.documentElement.removeAttribute("data-auto-demo-ready");
        frame.current?.contentWindow?.postMessage({type:"wonday-demo-reset",run:session,role:step.role,startApp:entryApp,resetBackend:false},location.origin);
        await ready();
        performed.current={index,session};
        await delay(700/pace,signal);
      } else if(step.destination||step.data){
        const win=frame.current?.contentWindow;if(!win)throw new Error("시연 화면을 불러오지 못했어요.");
        if(step.data)win.postMessage({type:"wonday-demo-data",action:step.data},location.origin);
        if(step.destination)win.postMessage({type:"wonday-demo-navigate",destination:step.destination},location.origin);
        performed.current={index,session};
        await delay(restoring?150:2200/pace,signal);
      } else {
        let target:HTMLElement|undefined;
        for(let attempts=0;attempts<100;attempts++){
          const doc=frame.current?.contentDocument;
          const current=doc&&new URL(doc.URL).searchParams.get("run")===String(session)&&doc.documentElement.dataset.autoDemoFrame;
          target=current&&doc&&step.selector?find(doc,step.selector,step.text):undefined;
          if(target)break;
          await playbackDelay(restoring?25:100,signal,()=>({running:playback.current.running,speed:1}));
        }
        if(!target)throw new Error(`‘${step.title}’의 기존 화면 요소를 찾지 못했어요. 화면을 확인한 뒤 다시 시도해 주세요.`);
        scrollCheckpoints.current.set(index,queryDemoElements(frame.current!.contentDocument!,"*").filter(element=>element.scrollHeight>element.clientHeight||element.scrollWidth>element.clientWidth).map(element=>({element,top:element.scrollTop,left:element.scrollLeft})));
        target.scrollIntoView({block:"center",inline:"nearest",behavior:!restoring&&step.action==="scroll"?"smooth":"instant"});
        await delay(restoring?30:step.action==="scroll"?600:120,signal);
        const bounds=target.getBoundingClientRect(),frameBounds=frame.current!.getBoundingClientRect();
        setCursor({x:frameBounds.left+bounds.left+bounds.width*.65,y:frameBounds.top+bounds.top+bounds.height/2});
        await delay(650/pace,signal);
        if(step.action==="fill")enter(target,step.value??"");
        else if(step.action!=="view"&&step.action!=="scroll"){setPulse(true);target.click();}
        performed.current={index,session};
        await delay((step.action==="view"||step.action==="scroll"?2600:1700)/pace,signal);
      }
      if(signal.aborted)return;
      advance();
    }
    void run().catch(problem=>{if(!signal.aborted){setError(problem instanceof Error?problem.message:"시연을 잠시 멈췄어요.");setRunning(false);}});
    return()=>controller.abort();
  },[index,retry,done,session,restoreTarget,entryApp,entryPending,step.role,step.selector,step.text,step.action,step.value,step.destination,step.data,step.title,steps.length]);
  function restart(app=entryApp){scrollCheckpoints.current.clear();nextRequested.current=false;setEntryApp(app);setEntryPending(app!=="farm");performed.current=null;setRestoreTarget(null);const nextSession=session+1;const doc=frame.current?.contentDocument;if(doc)doc.documentElement.removeAttribute("data-auto-demo-ready");frame.current?.contentWindow?.postMessage({type:"wonday-demo-reset",run:nextSession,role:app==="farm"?"EMPLOYER":"WORKER",startApp:app,resetBackend:true},location.origin);setSession(nextSession);setIndex(Math.max(0,liveDemoSteps("automatic").findIndex(item=>item.app===app)));setDone(false);setError("");setPulse(false);setRunning(true);}
  function next(){if(done||restoreTarget!==null||entryPending)return;nextRequested.current=true;playback.current={...playback.current,running:true};setRunning(true);if(error){setError("");setRetry(value=>value+1);}}
  function jumpToApp(app:DemoApp){restart(app);}
  function previous(){
    if(previousPlan.target===null||restoreTarget!==null||entryPending)return;
    const target=previousPlan.target,completed=performed.current;
    const sameScene=completed?.session===session && (completed.index===target || completed.index===index && (step.action==="view"||step.action==="scroll"));
    if(sameScene){
      for(const checkpoint of scrollCheckpoints.current.get(index)??[])if(checkpoint.element.isConnected){checkpoint.element.scrollTop=checkpoint.top;checkpoint.element.scrollLeft=checkpoint.left;}
      nextRequested.current=false;playback.current={...playback.current,running:false};setRunning(false);setDone(false);setError("");setPulse(false);
      performed.current={index:target,session};setIndex(target);return;
    }
    restart(previousPlan.app);setRestoreTarget(target);
  }
  return <div ref={root} tabIndex={-1} className={"live-auto-demo"+(restoreTarget!==null?" is-restoring":"")} role="dialog" aria-modal="true" aria-label="기존 화면 자동 시연">
    <iframe ref={frame} title="WON데이 기존 화면 시연" src={frameSource} />
    <section className="live-tour-controls" aria-label="자동 시연 제어">
      <div className="live-tour-stage">
      <header><div className="live-tour-header-actions"><span className="live-tour-speed"><span className="live-tour-speed-value" aria-hidden="true">{speed}배속</span><svg className="live-tour-speed-chevron" width="8" height="8" viewBox="0 0 10 10" aria-hidden="true"><path d="m1 3 4 5 4-5Z" fill="currentColor"/></svg><select aria-label="시연 재생 속도" value={speed} onChange={e=>setSpeed(Number(e.currentTarget.value))}><option value={1}>1배속</option><option value={2}>2배속</option><option value={3}>3배속</option></select></span><button type="button" aria-label="자동 시연 종료" onClick={onClose}>×</button></div></header>
      <div role="status"><small>{restoreTarget!==null?"선택한 장면 준비 중":done?"시연 완료":`${index+1} / ${steps.length}`}</small><div className="live-tour-step-heading"><h3>{done?"일자리부터 보상까지 확인했어요":step.title}</h3><div className="live-tour-step-arrows"><button type="button" aria-label="이전 단계" onClick={previous} disabled={previousPlan.target===null||restoreTarget!==null||entryPending}><svg viewBox="0 0 16 16" width="12" height="12" aria-hidden="true"><path d="M11 3 4 8l7 5Z" fill="currentColor" /></svg></button><button type="button" aria-label="다음 단계" disabled={done||restoreTarget!==null||entryPending} onClick={next}><svg viewBox="0 0 16 16" width="12" height="12" aria-hidden="true"><path d="m5 3 7 5-7 5Z" fill="currentColor" /></svg></button></div></div><p>{error||step.note||"현재 앱의 실제 메뉴와 입력 화면을 자동으로 진행합니다."}</p></div>
      <progress max={steps.length} value={done?steps.length:index+1} aria-label="시연 진행률" />
      <div className="live-tour-buttons"><button type="button" onClick={()=>restart()}>처음부터</button><button type="button" disabled={restoreTarget!==null} className="live-tour-play" aria-label={done?"다시 재생":running?"일시정지":error?"다시 시도":"계속 재생"} title={done?"다시 재생":running?"일시정지":error?"다시 시도":"계속 재생"} onClick={()=>{if(done)restart();else{if(error)setRetry(value=>value+1);setError("");setRunning(v=>!v);}}}><svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">{running&&!done?<><rect x="6" y="4" width="4" height="16" rx="1"/><rect x="14" y="4" width="4" height="16" rx="1"/></>:<path d="M7 4v16l13-8Z"/>}</svg></button></div>
      </div>
      <div className="live-tour-apps" aria-label="앱별 시연 진행 상황">{demoAppProgress(steps,index,done).map((app,position)=><button type="button" key={app.id} className={"live-tour-app"+(app.completed===app.total?" is-complete":"")} aria-current={app.active?"step":undefined} aria-label={`${app.label} 시연으로 이동`} disabled={restoreTarget!==null} onClick={()=>jumpToApp(app.id)}>
        <span className="live-tour-app-marker" aria-hidden="true">{app.completed===app.total?"✓":position+1}</span><strong>{app.label}</strong><span>{app.completed===app.total?"완료":app.active?"진행 중":app.completed?"이어서 진행 예정":"대기"}</span>
        <small>{app.completed} / {app.total}</small>
      </button>)}</div>
    </section>
    {!done&&restoreTarget===null&&<div className={`live-tour-cursor ${pulse?"is-clicking":""}`} aria-hidden="true" style={{transform:`translate(${cursor.x}px,${cursor.y}px)`,transitionDuration:`${550/speed}ms`}}><img src="/cursors/blue-circle.svg?v=2" alt=""/><i/></div>}
  </div>;
}
