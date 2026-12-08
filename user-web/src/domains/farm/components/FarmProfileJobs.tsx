import { useLayoutEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { FarmFilterFields } from "./FarmSearchControls";
import { emptyFarmFilters, hasFarmFilters } from "../model/farmSearch";
import type { FarmFilters, FarmProfilePage, FarmResume } from "../model/farmSearch";
import type { FarmJob } from "./FarmDiscovery";

export default function FarmProfileJobs({ page, onPageChange, saved, matched, jobs, preferences, onSavePreferences, resume, onSaveResume, onBrowse, preferencesContent, resumeContent }: {
  page: FarmProfilePage;
  onPageChange: (page: FarmProfilePage) => void;
  saved: ReactNode;
  matched: ReactNode;
  jobs: FarmJob[];
  preferences: FarmFilters;
  onSavePreferences: (filters: FarmFilters) => void;
  resume: FarmResume;
  onSaveResume: (value: FarmResume) => void;
  onBrowse: () => void;
  preferencesContent?: ReactNode;
  resumeContent?: ReactNode;
}) {
  const [draft, setDraft] = useState(preferences);
  const profileRoot = useRef<HTMLDivElement>(null);
  const settingsForm = useRef<HTMLFormElement>(null);
  const resumeForm = useRef<HTMLFormElement>(null);
  const resumeHost = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    const editor = page === "맞춤 설정" ? "preferences" : page === "이력서·경력" ? "resume" : null;
    if (!editor) return;
    const frame = requestAnimationFrame(() => {
      const section = profileRoot.current?.querySelector<HTMLElement>('[data-profile-editor="' + editor + '"]');
      const screen = section?.closest<HTMLElement>(".farm-screen");
      if (!section || !screen) return;
      screen.scrollTo({ top: screen.scrollTop + section.getBoundingClientRect().top - screen.getBoundingClientRect().top - 12, behavior: "instant" });
    });
    return () => cancelAnimationFrame(frame);
  }, [page]);
  return (
    <div ref={profileRoot} className="farm-profile-jobs" aria-label="내 일자리와 프로필 설정">
      {page === "제안받은 일자리" && <p className="farm-empty">받은 일자리 제안이 없어요.</p>}
      {page === "찜한 일자리" && (saved || (
        <div className="farm-empty">
          <p>찜한 일자리가 없어요.</p>
          <button className="secondary" onClick={onBrowse}>일자리 둘러보기</button>
        </div>
      ))}
      {page === "맞춤 일자리" && (matched || (
        <div className="farm-empty">
          <p>{hasFarmFilters(preferences) ? "저장한 조건에 맞는 공고가 없어요." : "관심 조건을 설정하면 맞춤 공고를 볼 수 있어요."}</p>
          <button className="secondary" onClick={() => { setDraft(preferences); onPageChange("맞춤 설정"); }}>관심 조건 설정</button>
        </div>
      ))}
      <section className="farm-profile-section farm-profile-editor-section" data-profile-editor="resume" hidden={page!=="이력서·경력"}>
      <h3>이력서·경력</h3>
      <div ref={resumeHost} className="farm-salary-card">
      {resumeContent ?? <>
      {page !== "이력서·경력" && <button type="button" className="primary" aria-expanded={false} onClick={() => onPageChange("이력서·경력")}>이력서 수정</button>}
      {page === "이력서·경력" && (
        <form ref={resumeForm} aria-label="이력서·경력" className="farm-profile-form" onSubmit={(event) => {
          event.preventDefault();
          const form = new FormData(event.currentTarget);
          onSaveResume({
            summary: String(form.get("summary") ?? "").trim(),
            experience: String(form.get("experience") ?? "").trim(),
            vehicleOwnership: form.get("vehicleOwnership") === "예" ? "예" : "아니오",
          });
        }}>
          <label>자기소개 <textarea name="summary" defaultValue={resume.summary} maxLength={800} /></label>
          <label>농작업 경험 <textarea name="experience" defaultValue={resume.experience} maxLength={800} /></label>
          <fieldset className="farm-vehicle-ownership">
            <legend>차량 소유 여부</legend>
            <div>
              {["예", "아니오"].map((value) => <label key={value}>
                <input type="radio" name="vehicleOwnership" value={value} required defaultChecked={resume.vehicleOwnership === value} />
                {value}
              </label>)}
            </div>
          </fieldset>
          <button type="submit" className="primary">이력서 저장</button>
        </form>
      )}
      </>}
      </div>
      </section>
      <section className="farm-profile-section farm-profile-editor-section" data-profile-editor="preferences" hidden={page!=="맞춤 설정"&&page!=="맞춤 일자리"}>
      <h3>맞춤 설정</h3>
      <div className="farm-salary-card">
      {preferencesContent ?? <>
      {page !== "맞춤 설정" && <button type="button" className="primary" aria-expanded={false} onClick={() => { setDraft(preferences); onPageChange("맞춤 설정"); }}>맞춤 설정</button>}
      {page === "맞춤 설정" && (
        <form ref={settingsForm} aria-label="맞춤 설정" className="farm-profile-form" onSubmit={(event) => { event.preventDefault(); onSavePreferences(draft); }}>
          <FarmFilterFields fields={["region", "group", "crop", "experience", "type"]} filters={draft} jobs={jobs} onChange={setDraft} />
          <div className="farm-filter-actions">
            <button type="button" className="secondary" onClick={() => setDraft(emptyFarmFilters)}>조건 초기화</button>
            <button type="submit" className="primary">관심 조건 저장</button>
          </div>
        </form>
      )}
      </>}
      </div>
      </section>
    </div>
  );
}
