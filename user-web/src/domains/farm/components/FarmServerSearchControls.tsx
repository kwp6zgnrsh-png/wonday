import { useState } from "react";
import { postingWorkGroups } from "../model/farmJobCreateModel";
import { emptyServerSearch, normalizeServerSearch } from "../model/farmServerSearch";
import type { FarmServerSearch } from "../model/farmServerSearch";
import { useFarmSearchOptions } from "../hooks/useFarmSearchOptions";
export default function FarmServerSearchControls({ memberId, applied, onApply, onCheckSession }: {
  memberId: number; applied: FarmServerSearch; onApply: (value: FarmServerSearch) => void; onCheckSession: () => void;
}) {
  const options = useFarmSearchOptions(memberId), [draft, setDraft] = useState(applied), [error, setError] = useState("");
  const [province, setProvince] = useState(""), [district, setDistrict] = useState(""), [day, setDay] = useState(""), [cropQuery, setCropQuery] = useState("");
  const [panel, setPanel] = useState(0);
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
    try { const normalized = normalizeServerSearch(value); setError(""); setDraft(normalized); onApply(normalized); }
    catch (e) { setError(e instanceof Error ? e.message : "검색 조건을 확인해 주세요."); }
  }
  return <form className="farm-search-editor farm-server-search" role="search" aria-label="공고 서버 상세검색"
    onSubmit={e => { e.preventDefault(); apply(draft); }}>
    <div className="farm-segmented farm-search-panel-tabs" role="group" aria-label="검색 조건 분류">
      {["근무지역", "품목", "작업군", "근무일·시간"].map((label, index) => <button type="button" key={label} aria-pressed={panel === index} onClick={() => setPanel(index)}>{label}</button>)}
    </div>
    <p className="fine">같은 항목은 하나라도 일치, 다른 항목은 모두 일치하는 공고를 검색해요.</p>
    <p className="fine">선택지를 불러오지 못해도 검색어·날짜·시간·작업군으로 검색할 수 있어요. 검색 주소가 4,096바이트를 넘으면 선택을 줄여 주세요.</p>
    {options.loading && <p role="status">검색 선택지를 불러오고 있어요.</p>}
    {options.error && <><p role="alert">{options.error.message}</p><button type="button" className="secondary" onClick={options.error.sessionChanged ? onCheckSession : options.retry}>{options.error.sessionChanged ? "로그인 상태 확인" : "검색 선택지 다시 조회"}</button></>}
    <fieldset hidden={panel !== 0} disabled={!options.data}><legend>근무지역</legend><div className="form-grid">
      <label>시·도<select value={province} onChange={e => { setProvince(e.currentTarget.value); setDistrict(""); }}>
        <option value="">시·도 선택</option>{provinces.map(([code, name]) => <option key={code} value={code}>{name}</option>)}</select></label>
      <label>시·군·구<select value={district} disabled={!province} onChange={e => setDistrict(e.currentTarget.value)}>
        <option value="">선택한 시·도 전체</option>{districts.filter(d => d.provinceCode === province).map(d => <option key={d.code} value={d.code}>{d.name}</option>)}</select></label>
    </div><button type="button" className="secondary" disabled={!province} onClick={() => { try { const regions = normalizeServerSearch({ ...emptyServerSearch, regions: [...draft.regions, district || province] }).regions; setDraft({ ...draft, regions }); setError(""); } catch (e) { setError(e instanceof Error ? e.message : "지역을 확인해 주세요."); } }}>지역 추가</button>
      <div className="farm-active-filters">{draft.regions.map(code => <button type="button" key={code}
        onClick={() => setDraft(v => ({ ...v, regions: v.regions.filter(c => c !== code) }))}>{label(code)} ×</button>)}</div>
    </fieldset>
    <fieldset hidden={panel !== 1} disabled={!options.data}><legend>품목</legend><div>
      <label>품목 찾기<input value={cropQuery} onChange={e => setCropQuery(e.currentTarget.value)} placeholder="예: 사과" /></label>
      <label>품목 (여러 개 선택 가능)<select multiple size={4} value={[...draft.cropCodes]}
        onChange={e => { const values = [...e.currentTarget.selectedOptions].map(o => o.value); setDraft(v => ({ ...v, cropCodes: values })); }}>
        {crops.filter(c => c.name.includes(cropQuery) || draft.cropCodes.includes(c.code)).map(c => <option key={c.code} value={c.code}>{c.name}</option>)}</select></label>
      </div></fieldset>
    <fieldset hidden={panel !== 2} disabled={sessionBlocked}><legend>작업군</legend><div><label>작업군 (여러 개 선택 가능)<select multiple size={4} value={[...draft.workGroupIds]}
        onChange={e => { const values = [...e.currentTarget.selectedOptions].map(o => o.value); setDraft(v => ({ ...v, workGroupIds: values })); }}>
        {postingWorkGroups.map(([code, name]) => <option key={code} value={code}>{name}</option>)}</select></label></div>
    </fieldset>
    <fieldset hidden={panel !== 3}><legend>근무일·시간</legend><label>근무일<input type="date" value={day} onChange={e => setDay(e.currentTarget.value)} /></label>
      <button type="button" className="secondary" disabled={!day} onClick={() => { try { setDraft(normalizeServerSearch({ ...draft, dates: [...draft.dates, day] })); setDay(""); } catch (e) { setError(e instanceof Error ? e.message : "날짜를 확인해 주세요."); } }}>날짜 추가</button>
      <div className="farm-active-filters">{draft.dates.map(d => <button type="button" key={d} onClick={() => setDraft(v => ({ ...v, dates: v.dates.filter(x => x !== d) }))}>{d} ×</button>)}</div>
      <div className="form-grid"><label>시작 시간<input type="time" value={draft.startTime} onChange={e => { const value = e.currentTarget.value; setDraft(v => ({ ...v, startTime: value })); }} /></label>
        <label>종료 시간<input type="time" value={draft.endTime} onChange={e => { const value = e.currentTarget.value; setDraft(v => ({ ...v, endTime: value })); }} /></label></div>
      <p className="fine">근무 전체가 범위 안에 들어오는 일정을 검색해요. 한쪽만 입력하면 입력한 쪽만 적용해요.</p>
    </fieldset>
    <label>검색어<input value={draft.q} onChange={e => { const value = e.currentTarget.value; setDraft(v => ({ ...v, q: value })); }} placeholder="예: 사과 수확 이천" /></label>
    <p className="fine">공백 정리·중복 제거 후 100자·10단어까지, 모든 단어를 제목·작업 내용·주소에서 검색해요.</p>
    {error && <p role="alert" className="farm-auth-error">{error}</p>}
    <div className="farm-search-actions"><button type="button" className="secondary" onClick={() => apply(emptyServerSearch)}>조건 초기화</button>
      <button type="submit" className="primary" disabled={sessionBlocked}>검색 적용</button></div>
  </form>;
}
