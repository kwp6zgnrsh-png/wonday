import { postingWorkGroups, validPostingDate } from "./farmJobCreateModel";
export type SearchDistrict = Readonly<{ provinceCode: string; code: string; provinceName: string; name: string }>;
export type FarmServerSearch = Readonly<{ regions: readonly string[]; cropCodes: readonly string[]; workGroupIds: readonly string[];
  dates: readonly string[]; startTime: string; endTime: string; q: string }>;
export const emptyServerSearch: FarmServerSearch = Object.freeze({ regions: [], cropCodes: [], workGroupIds: [], dates: [], startTime: "", endTime: "", q: "" });
export function normalizeServerSearch(value: FarmServerSearch): FarmServerSearch {
  const list = (items: readonly string[], max: number) => {
    if (!Array.isArray(items) || items.length > max || items.some(v => typeof v !== "string" || !v)) throw new Error("검색 조건의 개수와 값을 확인해 주세요.");
    return [...new Set(items)].sort();
  };
  const regions = list(value.regions, 100), cropCodes = list(value.cropCodes, 100), workGroupIds = list(value.workGroupIds, 6), dates = list(value.dates, 366);
  if (regions.some(v => !/^(?:\d{2}|\d{5})$/.test(v)) || cropCodes.some(v => !/^[A-Za-z0-9]{1,40}$/.test(v)) ||
    workGroupIds.some(v => !postingWorkGroups.some(([code]) => code === v)) || dates.some(v => !validPostingDate(v)))
    throw new Error("지역·품목·작업군·근무일을 확인해 주세요.");
  for (const t of [value.startTime, value.endTime]) if (t && !/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(t)) throw new Error("시간 형식을 확인해 주세요.");
  if (value.startTime && value.endTime && value.startTime >= value.endTime) throw new Error("시작 시간은 종료 시간보다 빨라야 해요.");
  const words = [...new Set(value.q.toLowerCase().split(/\s+/u).filter(Boolean))];
  const q = words.join(" ");
  if ([...q].length > 100 || words.length > 10) throw new Error("공백 정리·중복 제거 후 검색어는 100자·10단어까지 입력해 주세요.");
  return { regions: regions.filter(v => v.length === 2 || !regions.includes(v.slice(0, 2))), cropCodes, workGroupIds, dates,
    startTime: value.startTime, endTime: value.endTime, q };
}
export function serverSearchParams(search: FarmServerSearch): URLSearchParams {
  const value = normalizeServerSearch(search), params = new URLSearchParams();
  for (const name of ["regions", "cropCodes", "workGroupIds", "dates"] as const) for (const item of value[name]) params.append(name, item);
  for (const name of ["startTime", "endTime", "q"] as const) if (value[name]) params.set(name, value[name]);
  return params;
}
