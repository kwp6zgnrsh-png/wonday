import FarmTimePicker from "./FarmTimePicker";

import FarmCropPicker from "./FarmCropPicker";
import { useLayoutEffect, useRef, useState } from "react";
import { postingWorkGroups } from "../model/farmJobCreateModel";
import { emptyServerSearch, normalizeServerSearch } from "../model/farmServerSearch";
import type { FarmServerSearch } from "../model/farmServerSearch";
import { useFarmSearchOptions } from "../hooks/useFarmSearchOptions";
export default function FarmServerSearchControls({ memberId, applied, onApply, onCheckSession }: {
  memberId: number; applied: FarmServerSearch; onApply: (value: FarmServerSearch) => void; onCheckSession: () => void;
}) {
  const options = useFarmSearchOptions(memberId), [draft, setDraft] = useState(applied), [error, setError] = useState("");
  const [province, setProvince] = useState(""), [district, setDistrict] = useState(""), [day, setDay] = useState("");
  const [panel, setPanel] = useState(0);
  const [panelVisit, setPanelVisit] = useState(0);
  const formRef = useRef<HTMLFormElement>(null);
  useLayoutEffect(() => {
    if (!panelVisit || options.loading) return;
    const frame = requestAnimationFrame(() => {
      const target = formRef.current?.querySelector<HTMLElement>(".farm-search-filter-toolbar");
      const screen = target?.closest<HTMLElement>(".farm-screen");
      if (!target || !screen) return;
      screen.scrollTo({ top: screen.scrollTop + target.getBoundingClientRect().top - screen.getBoundingClientRect().top, behavior: "smooth" });
    });
    return () => cancelAnimationFrame(frame);
  }, [panel, panelVisit, options.loading]);
  const [conditionSummary, setConditionSummary] = useState<number | null>(null);
  const districts = options.data?.districts ?? [], provinces = [...new Map(districts.map(d => [d.provinceCode, d.provinceName])).entries()];
  const label = (code: string) => {
    if (code.length === 2) return (provinces.find(([id]) => id === code)?.[1] ?? "시·도 코드 " + code) + " 전체";
    const row = districts.find(d => d.code === code);
    return row ? row.provinceName + " " + row.name : "지역 코드 " + code;
  };
  const crops = options.data?.crops ?? [];
  const sessionBlocked = options.error?.sessionChanged === true;
  function apply(value: FarmServerSearch) {
    if (sessionBlocked) { setError("로그인 상태를 확인한 뒤 검색해 주세요."); return; }
    try { const normalized = normalizeServerSearch(value); setError(""); setDraft(normalized); setDay(""); setProvince(""); setDistrict(""); onApply(normalized); return true; }
    catch (e) { setError(e instanceof Error ? e.message : "검색 조건을 확인해 주세요."); }
  }
  return <form ref={formRef} className="farm-search-editor farm-server-search" role="search" aria-label="공고 서버 상세검색"
    onSubmit={e => {
      e.preventDefault();
      const form=e.currentTarget;
      const success=apply({...draft,regions:province?[...new Set([...draft.regions,district||province])]:draft.regions,dates:day?[...new Set([...draft.dates,day])]:draft.dates});
      if(!success)return;
      requestAnimationFrame(()=>{
        const target=form.closest('.farm-list')?.querySelector<HTMLElement>('.farm-list-toolbar');
        const screen=target?.closest<HTMLElement>('.farm-screen');
        if(target&&screen)screen.scrollTo({top:screen.scrollTop+target.getBoundingClientRect().top-screen.getBoundingClientRect().top-12,behavior:'smooth'});
      });
    }}>
    <div className="farm-search-filter-toolbar">
    <div className="farm-segmented farm-search-panel-tabs" role="group" aria-label="검색 조건 분류">
      {["근무지역", "품목", "작업군", "근무일·시간"].map((name,index)=><button type="button" key={name} aria-pressed={panel===index} onClick={()=>{setPanel(index);setPanelVisit(n=>n+1);}}>{name}</button>)}
    </div>

    </div>
    <div className="farm-unified-search">
      <label htmlFor="farm-unified-search-input">통합 검색</label>
      <div className="farm-unified-search-row">
        <input id="farm-unified-search-input" type="search" value={draft.q} placeholder="공고명, 작업 내용, 지역 검색"
          disabled={sessionBlocked} onChange={event => { const q = event.currentTarget.value; setDraft(value => ({ ...value, q })); }} />
        <button type="submit" className="primary" disabled={sessionBlocked}>검색</button>
      </div>
    </div>
    {options.loading && <p role="status">검색 선택지를 불러오고 있어요.</p>}
    {options.error && <><p role="alert">{options.error.message}</p><button type="button" className="secondary" onClick={options.error.sessionChanged ? onCheckSession : options.retry}>{options.error.sessionChanged ? "로그인 상태 확인" : "검색 선택지 다시 조회"}</button></>}
    <fieldset hidden={panel !== 0} disabled={!options.data}><legend>근무지역<button type="button" className="farm-search-section-reset" disabled={!draft.regions.length&&!province} onClick={()=>{setDraft(v=>({...v,regions:[]}));setProvince("");setDistrict("");}}>초기화</button></legend><div className="form-grid">
      <label>시·도<select value={province} onChange={e => { setProvince(e.currentTarget.value); setDistrict(""); }}>
        <option value="">시·도 선택</option>{provinces.map(([code, name]) => <option key={code} value={code}>{name}</option>)}</select></label>
      <label>시·군·구<select value={district} disabled={!province} onChange={e => setDistrict(e.currentTarget.value)}>
        <option value="">전체</option>{districts.filter(d => d.provinceCode === province).map(d => <option key={d.code} value={d.code}>{d.name}</option>)}</select></label>
    </div><button type="button" className="secondary" disabled={!province} onClick={() => { try { const regions = normalizeServerSearch({ ...emptyServerSearch, regions: [...draft.regions, district || province] }).regions; setDraft({ ...draft, regions }); setProvince(""); setDistrict(""); setError(""); } catch (e) { setError(e instanceof Error ? e.message : "지역을 확인해 주세요."); } }}>지역 추가</button>
      <div className="farm-active-filters farm-preference-region-tags">{draft.regions.map(code => <button type="button" key={code}
        onClick={() => {setDraft(v => ({ ...v, regions: v.regions.filter(c => c !== code) }));setProvince("");setDistrict("");}}>{label(code)} ×</button>)}</div>
    </fieldset>
    <fieldset hidden={panel !== 1} disabled={!options.data}><legend>품목<button type="button" className="farm-search-section-reset" disabled={!draft.cropCodes.length} onClick={()=>setDraft(v=>({...v,cropCodes:[]}))}>초기화</button></legend>
     <FarmCropPicker crops={crops} selected={draft.cropCodes} onChange={cropCodes=>setDraft(v=>({...v,cropCodes}))} onError={setError}/>
    </fieldset>
    <fieldset hidden={panel !== 2} disabled={sessionBlocked}><legend>작업군<button type="button" className="farm-search-section-reset" disabled={!draft.workGroupIds.length} onClick={()=>setDraft(v=>({...v,workGroupIds:[]}))}>초기화</button></legend>
     <div className="farm-search-work-groups">{postingWorkGroups.map(([code,name])=><label key={code}><input type="checkbox" checked={draft.workGroupIds.includes(code)} onChange={e=>{const checked=e.currentTarget.checked;setDraft(v=>({...v,workGroupIds:checked?[...v.workGroupIds,code]:v.workGroupIds.filter(c=>c!==code)}));}}/><span>{name}</span></label>)}</div>
    </fieldset>
    <fieldset hidden={panel !== 3}><legend>근무일·시간</legend><label>근무일<input type="date" value={day} onChange={e => setDay(e.currentTarget.value)} /></label>
      <button type="button" className="secondary" disabled={!day} onClick={() => { try { setDraft(normalizeServerSearch({ ...draft, dates: [...draft.dates, day] })); setDay(""); } catch (e) { setError(e instanceof Error ? e.message : "날짜를 확인해 주세요."); } }}>날짜 추가</button>
      <div className="farm-active-filters">{draft.dates.map(d => <button type="button" key={d} onClick={() => setDraft(v => ({ ...v, dates: v.dates.filter(x => x !== d) }))}>{d} ×</button>)}</div>
      <div className="form-grid farm-search-time-grid">
       <FarmTimePicker label="시작 시간" value={draft.startTime} onChange={startTime=>setDraft(v=>({...v,startTime}))}/>
       <FarmTimePicker label="종료 시간" value={draft.endTime} onChange={endTime=>setDraft(v=>({...v,endTime}))}/>
      </div>
    </fieldset>
    <label className="farm-keyword">검색어<input type="search" name="q" value={draft.q} maxLength={200} placeholder="공고 제목·작업 내용·작업지 검색" disabled={sessionBlocked} onChange={event=>setDraft(value=>({...value,q:event.currentTarget.value}))}/></label>
    <p className="fine">입력한 단어를 공고 제목·작업 내용·주소에서 검색해요. 여러 단어는 모두 포함된 공고를 찾아요.</p>
    <div className="farm-search-summary-toolbar">
      <h3 className="farm-search-summary-title">설정 조건 필터<button type="button" className="farm-search-section-reset" onClick={()=>{setProvince("");setDistrict("");setDay("");setConditionSummary(null);apply(emptyServerSearch);}}>초기화</button></h3>
    <div className="farm-search-condition-summary" aria-label="선택한 검색 조건">
      {[
        {name:"근무지역",values:[...new Set([...draft.regions,...(province?[district||province]:[])])].map(label)},
        {name:"품목",values:draft.cropCodes.map(code=>crops.find(c=>c.code===code)?.name??code)},
        {name:"작업군",values:draft.workGroupIds.map(code=>postingWorkGroups.find(([id])=>id===code)?.[1]??code)},
        {name:"근무일",values:[...new Set([...draft.dates,...(day?[day]:[])])]},
      ].map(({name,values},index)=><div className="farm-search-condition-item" key={name}>
        <button type="button" className={values.length ? "has-selection" : undefined} aria-expanded={conditionSummary===index} onClick={()=>setConditionSummary(conditionSummary===index?null:index)}>{index===0?<span className="farm-region-filter-label">근무<br/>지역</span>:name} <b>{values.length}</b><span className="farm-condition-triangle" aria-hidden="true">▾</span></button>
        {conditionSummary===index&&<div className="farm-search-condition-values" role="region" aria-label={"선택한 "+name}>
          {values.length?values.map(value=><span className="farm-selected-condition" key={value}>{value}</span>):<span>선택한 조건이 없어요.</span>}
          {index===3&&(draft.startTime||draft.endTime)&&<span className="farm-selected-condition">{draft.startTime||"시작 제한 없음"} ~ {draft.endTime||"종료 제한 없음"}</span>}
        </div>}
      </div>)}
    </div>
      <div className="farm-search-filter-buttons">
       <button type="submit" className="primary farm-search-apply" disabled={sessionBlocked}>적용</button>
       <button type="button" className="farm-search-reset-icon" aria-label="새로고침" title="조건 초기화" onClick={()=>{setProvince("");setDistrict("");setDay("");setConditionSummary(null);apply(emptyServerSearch);}}>새로고침</button>
      </div>
    </div>
    {error && <p role="alert" className="farm-auth-error">{error}</p>}
  </form>;
}
