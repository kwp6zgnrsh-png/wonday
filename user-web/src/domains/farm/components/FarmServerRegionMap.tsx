import { useEffect, useState } from "react";
import FarmRegionMap from "./FarmRegionMap";
import { useFarmSearchOptions } from "../hooks/useFarmSearchOptions";

export default function FarmServerRegionMap({ memberId, selectedCode, onChooseCode, onCheckSession }: {
  memberId: number;
  selectedCode: string;
  onChooseCode: (code: string) => void;
  onCheckSession: () => void;
}) {
  const options = useFarmSearchOptions(memberId);
  const [error, setError] = useState("");
  const districts = options.data?.districts.filter(d => d.provinceCode === "41") ?? [];
  const selected = districts.find(d => d.code === selectedCode)?.name ?? "";
  const invalidSelection = !!options.data && !options.error && selectedCode !== "41" && !districts.some(d => d.code === selectedCode);
  useEffect(() => {
    if (invalidSelection) onChooseCode("41");
  }, [invalidSelection, onChooseCode]);
  function retryRegions() {
    setError("");
    options.retry();
  }
  function choose(name: string) {
    if (!options.data || options.error) return;
    if (!name) { setError(""); onChooseCode("41"); return; }
    const matches = districts.filter(d => d.name === name);
    if (matches.length !== 1) {
      setError("선택한 지역 정보를 확인하지 못했어요. 지역 목록을 다시 불러와 주세요.");
      return;
    }
    setError("");
    onChooseCode(matches[0].code);
  }
  return <section className="farm-search-note" aria-label="시·군별 모집 현황">
    <p>경기도 지도에서 근무지역을 선택해 주세요. 상세검색 조건과 별도로 지역을 검색해요.</p>
    {options.loading && <p role="status">지도 지역을 확인하고 있어요.</p>}
    {options.error && <div role="alert"><p>{options.error.message}</p><button type="button" className="secondary"
      onClick={options.error.sessionChanged ? onCheckSession : retryRegions}>{options.error.sessionChanged ? "로그인 상태 확인" : "지역 목록 다시 조회"}</button></div>}
    {invalidSelection && <p role="status">선택한 지역이 목록에서 제외되어 경기도 전체로 전환하고 있어요.</p>}
    {options.data && !options.error && !invalidSelection && <>
      <button type="button" className="secondary" onClick={() => choose("")}>경기도 전체</button>
      <FarmRegionMap jobs={[]} selected={selected} onChoose={choose} showCounts={false} />
      <p className="fine">지역 정보가 등록된 공고를 조회해요. 공고 건수는 아래에서 조회한 목록을 기준으로 표시해요.</p>
    </>}
    {error && <div role="alert"><p>{error}</p><button type="button" className="secondary" onClick={retryRegions}>지역 목록 다시 조회</button></div>}
  </section>;
}
