import FarmTimePicker from "./FarmTimePicker";
import { useEffect, useMemo, useState } from "react";
import { FarmJobCreateError, getPostingOptions } from "../api/farmJobCreateApi";
import { postingDraft, postingWorkGroups } from "../model/farmJobCreateModel";
import type { PostingOptions } from "../model/farmJobCreateModel";
import type { FarmJobCreation } from "../hooks/useFarmJobCreation";
import FarmWorkdayPicker from "./FarmWorkdayPicker";
import FarmWorkplacePicker from "./FarmWorkplacePicker";
import FarmCreateSearchRegion from "./FarmCreateSearchRegion";

import { experienceOptions } from "../model/farmSearch";

export default function FarmJobCreate({ memberId, creation, onCheckSession, onMyJobs }: {
  memberId: number; creation: FarmJobCreation; onCheckSession: () => void; onMyJobs: () => void;
}) {
  const [checkedPosting,setCheckedPosting]=useState(""),[confirmedRecovery,setConfirmedRecovery]=useState(false);
  const [formVersion,setFormVersion]=useState(0);
  const [attempt, setAttempt] = useState(0);
  const owner = useMemo(() => ({ memberId, attempt }), [memberId, attempt]);
  const [optionsState, setOptionsState] = useState<{ owner: typeof owner; data: PostingOptions | null; error: FarmJobCreateError | null } | null>(null);
  const [city, setCity] = useState(""), [place, setPlace] = useState(""), [cropQuery, setCropQuery] = useState("");
  const [crop, setCrop] = useState(""), [localError, setLocalError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    const hide = () => controller.abort();
    const show = (event: PageTransitionEvent) => { if (event.persisted) setAttempt(n => n + 1); };
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", show);
    void getPostingOptions(memberId, controller.signal).then(data => {
      if (!controller.signal.aborted) setOptionsState({ owner, data, error: null });
    }).catch(error => {
      if (!controller.signal.aborted) setOptionsState({ owner, data: null, error: error instanceof FarmJobCreateError ? error : new FarmJobCreateError("등록 선택지를 불러오지 못했어요.") });
    });
    return () => { controller.abort(); window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", show); };
  }, [owner, memberId]);
  const options = optionsState?.owner === owner ? optionsState.data : null;
  const optionsError = optionsState?.owner === owner ? optionsState.error : null;
  const blocked = creation.phase !== "editing" || options === null || !!optionsError?.sessionChanged;
  const address = city && place.trim() ? "경기도 " + city + " " + place.trim() : "";
  const shownCrops = options?.crops.filter(x => x.code === crop || !cropQuery.trim() || x.name.includes(cropQuery.trim()) || x.code.includes(cropQuery.trim())) ?? [];
  const error = creation.error ?? optionsError;
  return <>
    <h2>농작업 공고 등록</h2>
    <p>경기도 내 작업지와 날짜별 모집 조건을 입력해 주세요.</p>
    {error && <div className="farm-auth-error" role="alert"><p>{error.message}</p>{error.status !== null && <p>HTTP {error.status}</p>}</div>}
    {(creation.phase === "blocked" || error?.sessionChanged) && <button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button>}
    {creation.phase === "unknown" && <section aria-label="미확정 등록 결과 확인">
      <button type="button" className="primary" onClick={onMyJobs}>내 공고에서 등록 결과 확인</button>
      <p className="fine">내 공고에서 이번 요청으로 생성된 공고를 직접 확인한 뒤, 이 화면으로 돌아와 공고 번호를 입력해 주세요. 목록 조회만으로는 차단을 해제하지 않아요.</p>
      <label>확인한 공고 번호<input type="number" min="1" value={checkedPosting} onChange={e=>{setCheckedPosting(e.currentTarget.value);setConfirmedRecovery(false);}} /></label>
      <label><input type="checkbox" checked={confirmedRecovery} onChange={e=>setConfirmedRecovery(e.currentTarget.checked)} />이 공고가 이번 등록 요청의 결과임을 확인했어요.</label>
      <button type="button" className="secondary" disabled={!confirmedRecovery || !checkedPosting || creation.recovering} onClick={()=>{
        if(creation.recoveryRequestId!==null)void creation.confirmRecovered(Number(checkedPosting),creation.recoveryRequestId).then(done=>{
          if(done){setCheckedPosting("");setConfirmedRecovery(false);setCity("");setPlace("");setCrop("");setCropQuery("");setLocalError("");setFormVersion(n=>n+1);}
        });
      }}>{creation.recovering?"등록 결과 확인 중…":"이 요청 확인 완료 · 새 공고 작성"}</button>
      {creation.recoveryError&&<p role="alert" className="farm-auth-error">{creation.recoveryError}</p>}
    </section>}
    {creation.phase === "success" && creation.result ? <section className="farm-query-notice" aria-label="공고 등록 결과">
      <h3>공고를 등록했어요.</h3>
      <p>공고 번호 {creation.result.jobPostingId} · 근무일 {creation.result.schedules.length}일 · 하루 {creation.result.headcount}명</p>
      <button type="button" className="primary" onClick={onMyJobs}>내 공고 확인</button>
      <button type="button" className="secondary" onClick={() => { creation.reset(); setCity(""); setPlace(""); setCrop(""); setCropQuery(""); setLocalError(""); }}>다른 공고 등록</button>
    </section> : creation.phase === "blocked" || creation.phase === "unknown" && creation.error?.sessionChanged || optionsError?.sessionChanged ? null : <>
      {!options && !optionsError && <p role="status">서버의 품목을 불러오고 있어요.</p>}
      {optionsError && !optionsError.sessionChanged && <button type="button" className="secondary" onClick={() => setAttempt(n => n + 1)}>등록 선택지 다시 조회</button>}
      <form key={formVersion} onInvalidCapture={event => {
        // HTML 필수 검증은 onSubmit보다 먼저 실행된다. 화면 밖 말풍선 대신 등록 버튼 옆에 안내한다.
        event.preventDefault();
        const first = Array.from(event.currentTarget.elements).find((element): element is HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement =>
          (element instanceof HTMLInputElement || element instanceof HTMLSelectElement || element instanceof HTMLTextAreaElement) && element.willValidate && !element.validity.valid);
        const labels: Record<string, string> = { title: '공고 제목', cropCode: '품목', workGroupId: '작업군', description: '작업 내용',
          provinceCode: '검색 시·도', districtCode: '검색 시·군·구', place: '작업장 상세 위치', wage: '일급', count: '모집 인원' };
        setLocalError(first?.name === 'searchRegionConfirmed' ? '작업지 주소와 선택한 검색 지역을 확인한 뒤 확인란에 체크해 주세요.' :
          `${labels[first?.name ?? ''] ?? '필수 입력 항목'}을 확인해 주세요.`);
      }} onSubmit={event => {
        event.preventDefault();
        if (blocked || !options) return;
        try { const draft = postingDraft(new FormData(event.currentTarget), options); setLocalError(""); void creation.submit(draft); }
        catch (problem) { setLocalError(problem instanceof Error ? problem.message : "입력 내용을 확인해 주세요."); }
      }}>
        <fieldset className="farm-create-fields" disabled={blocked}>
          <legend className="sr-only">공고 등록 내용</legend>
          <label>공고 제목<input name="title" maxLength={200} required placeholder="어떤 일을 함께하나요?" /></label>
          <div className="form-grid">
            <label>품목 검색<input value={cropQuery} onChange={event => setCropQuery(event.currentTarget.value)} placeholder="예: 사과" /></label>
            <label>품목<select name="cropCode" value={crop} required onChange={event => setCrop(event.currentTarget.value)}>
              <option value="">품목 선택</option>{shownCrops.map(x => <option value={x.code} key={x.code}>{x.name}</option>)}
            </select></label>
          </div>
          <label>작업군<select name="workGroupId" required defaultValue=""><option value="">작업군 선택</option>
            {postingWorkGroups.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select></label>
          <p className="fine">작업군은 품목과 별도로 6개 중에서 직접 선택해 주세요.</p>
          <label>작업 내용<textarea name="description" required placeholder="작업 내용과 준비물을 알려주세요" /></label>
          <label>필요 경력 (선택)<select name="experience" defaultValue=""><option value="">경력 조건 미기재</option>{experienceOptions.map(x => <option key={x}>{x}</option>)}</select></label>
          <label>복리후생·교통 안내 (선택)<input name="benefits" placeholder="예: 작업장 집결 장소와 교통편" /></label>

          <FarmCreateSearchRegion memberId={memberId} address={address} disabled={blocked} onCheckSession={onCheckSession} onRegionNameChange={setCity}>
            <label>작업장 상세 위치<input name="place" value={place} required maxLength={450} onChange={event => setPlace(event.currentTarget.value)} placeholder="예: 장호원읍 샘터길 12" /></label>
            <input type="hidden" name="city" value={city} />
            <input type="hidden" name="workLocation" value={address} />
            <FarmWorkplacePicker compact address={address} disabled={blocked} />
          </FarmCreateSearchRegion>
          <FarmWorkdayPicker />
          <aside className="farm-create-time-notice" aria-label="근무시간 입력 안내">
            <p><span aria-hidden="true">✓</span><span>선택한 날짜에 아래의 같은 날 근무시간을 적용해요.</span></p>
            <p><span aria-hidden="true">✓</span><span>휴게가 없으면 휴게 시각 두 칸을 모두 비워 주세요.</span></p>
          </aside>
          <FarmCreateTimes disabled={blocked} />
          <hr className="farm-create-pay-divider" />
          <div className="form-grid">
            <label>일급 (원)<input name="wage" type="number" min="1" step="1" required defaultValue="120000" /></label>
            <label>하루 모집 인원<input name="count" type="number" min="1" step="1" required defaultValue="2" /></label>
          </div>
          {localError && <p className="farm-auth-error" role="alert">{localError}</p>}
          <button type="submit" className="primary">{creation.phase === "submitting" ? "공고 등록 중…" : "공고 등록하기 ↗"}</button>
        </fieldset>
      </form>
    </>}
  </>;
}

function FarmCreateTimes({ disabled }: { disabled: boolean }) {
  const [values, setValues] = useState<Record<string, string>>({ start: "", end: "", rs: "", re: "" });
  return <div className="form-grid farm-create-times">{[["start", "근무 시작"], ["end", "근무 종료"], ["rs", "무급 휴게 시작"], ["re", "무급 휴게 종료"]].map(([name, label]) =>
    <div key={name}>
      <input type="hidden" name={name} value={values[name]} />
      <FarmTimePicker label={label} value={values[name]} placeholder="-- : --" disabled={disabled} onChange={value => setValues(current => ({ ...current, [name]: value }))} />
    </div>
  )}</div>;
}
