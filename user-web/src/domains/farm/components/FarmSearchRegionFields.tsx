import type { SearchDistrict } from "../model/farmServerSearch";
export type RegionChoice = Readonly<{ provinceCode: string; districtCode: string }>;
export default function FarmSearchRegionFields({ districts, value, onChange, disabled = false, provinceOnly }: {
  districts: readonly SearchDistrict[]; value: RegionChoice; onChange: (v: RegionChoice) => void; disabled?: boolean; provinceOnly?: string;
}) {
  const provinces = [...new Map(districts.map(d => [d.provinceCode, d.provinceName])).entries()];
  return <div className="form-grid">
    <label>검색 시·도<select name="provinceCode" required value={value.provinceCode} disabled={disabled}
      onChange={e => onChange({ provinceCode: e.currentTarget.value, districtCode: "" })}>
      <option value="">시·도 선택</option>{provinces.filter(([code]) => !provinceOnly || code === provinceOnly).map(([code, name]) => <option key={code} value={code}>{name}</option>)}
    </select></label>
    <label>검색 시·군·구<select name="districtCode" required value={value.districtCode} disabled={disabled || !value.provinceCode}
      onChange={e => onChange({ ...value, districtCode: e.currentTarget.value })}>
      <option value="">시·군·구 선택</option>{districts.filter(d => d.provinceCode === value.provinceCode).map(d => <option key={d.code} value={d.code}>{d.name}</option>)}
    </select></label>
  </div>;
}
