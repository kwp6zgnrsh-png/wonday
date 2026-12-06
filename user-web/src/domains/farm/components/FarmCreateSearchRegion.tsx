import type { ReactNode } from "react";
import { useMemo, useState } from "react";
import FarmSearchRegionFields from "./FarmSearchRegionFields";
import type { RegionChoice } from "./FarmSearchRegionFields";
import { useFarmSearchOptions } from "../hooks/useFarmSearchOptions";
export default function FarmCreateSearchRegion({ memberId, address, disabled, onCheckSession, onRegionNameChange, children }: { memberId: number; address: string; disabled: boolean; onCheckSession: () => void; onRegionNameChange?: (name: string) => void; children?: ReactNode }) {
  const options = useFarmSearchOptions(memberId), owner = useMemo(() => ({ address }), [address]);
  const [choice, setChoice] = useState<{ owner: typeof owner; value: RegionChoice; confirmed: boolean } | null>(null);
  const current = choice?.owner === owner ? choice : { owner, value: onRegionNameChange && choice ? choice.value : { provinceCode: "41", districtCode: "" }, confirmed: false };
  return <section className="farm-search-region-fields" aria-label="공고 검색 지역 확인">
    <h3>{onRegionNameChange ? "작업장 위치" : "공고 검색 지역"}</h3>{!onRegionNameChange && <p className="fine">작업지 주소를 확인하고 검색에 사용할 지역을 선택해 주세요. 주소·지도 위치는 바뀌지 않아요.</p>}
    {options.loading && <p role="status">표준 지역 목록을 불러오고 있어요.</p>}
    {options.error && <><p role="alert">{options.error.message}</p><button type="button" className="secondary" onClick={options.error.sessionChanged ? onCheckSession : options.retry}>{options.error.sessionChanged ? "로그인 상태 확인" : "지역 목록 다시 조회"}</button></>}
    <FarmSearchRegionFields districts={options.data?.districts ?? []} value={current.value} provinceOnly="41"
      disabled={disabled || !options.data} onChange={value => { setChoice({ owner, value, confirmed: false }); onRegionNameChange?.(options.data?.districts.find(d => d.code === value.districtCode)?.name ?? ""); }} />
    {children}
    <label className="farm-create-region-confirm"><input type="checkbox" name="searchRegionConfirmed" value="yes" required checked={current.confirmed}
      disabled={disabled || !options.data || !current.value.districtCode}
      onChange={e => setChoice({ ...current, confirmed: e.currentTarget.checked })} />작업지 주소와 선택한 검색 지역을 확인했어요.</label>
  </section>;
}
