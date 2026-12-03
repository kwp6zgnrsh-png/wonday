import { isGyeonggiPin } from "./farmMapLocation";

export const postingWorkGroups = [
  ["OPEN_FIELD_HARVEST", "노지 수확"], ["OPEN_FIELD_TRANSPLANTING", "노지 정식"],
  ["OPEN_FIELD_PESTICIDE_SPRAYING", "노지 농약 살포"], ["FACILITY_HARVEST", "시설 수확"],
  ["FACILITY_TRANSPLANTING", "시설 정식"], ["FACILITY_PESTICIDE_SPRAYING", "시설 농약 살포"],
] as const;
export type PostingCode = Readonly<{ code: string; name: string }>;
export type PostingOptions = Readonly<{ crops: readonly PostingCode[]; workTypes?: readonly PostingCode[] }>;
export type PostingDraft = Readonly<{
  title: string; description: string; cropCode: string; workGroupId: string;
  provinceCode: string; districtCode: string;
  workLocation: string; latitude: number; longitude: number; timeZone: "GMT+9";
  headcount: number; dailyWage: number;
  schedules: readonly Readonly<{ workDate: string; plannedStartAt: string; plannedEndAt: string; breakStartAt: string | null; breakEndAt: string | null }>[];
}>;
export type PostingReceipt = Readonly<{ jobPostingId: number; employerId: number; headcount: number;
  schedules: readonly Readonly<{ workScheduleId: number; workDate: string; status: "OPEN" }>[] }>;
export function validPostingDate(value: string) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value) || value.slice(0, 4) === "0000") return false;
  const n = Date.parse(value + "T00:00:00Z");
  return Number.isFinite(n) && new Date(n).toISOString().slice(0, 10) === value;
}
function fail(message: string): never { throw new Error(message); }
export function postingDraft(form: FormData, options: PostingOptions): PostingDraft {
  const field = (name: string) => String(form.get(name) ?? "").trim();
  const title = field("title"), description = field("description");
  if (!title || title.length > 200 || !description) fail("공고 제목은 200자 이내로, 작업 내용은 필수로 입력해 주세요.");
  const cropCode = field("cropCode"), workGroupId = field("workGroupId");
  if (!options.crops.some(x => x.code === cropCode)) fail("품목을 목록에서 선택해 주세요.");
  if (!postingWorkGroups.some(x => x[0] === workGroupId)) fail("작업군을 직접 선택해 주세요.");
  const workLocation = field("workLocation");
  if (!workLocation || workLocation.length > 500 || field("pinAddress") !== workLocation || field("pinConfirmed") !== "yes") fail("현재 작업지 주소를 검색하고 지도에서 작업장 위치를 확정해 주세요.");
  const provinceCode = field("provinceCode"), districtCode = field("districtCode");
  if (!/^\d{2}$/.test(provinceCode) || !/^\d{5}$/.test(districtCode) || !districtCode.startsWith(provinceCode) || field("searchRegionConfirmed") !== "yes") fail("작업지의 검색 시·도와 시·군·구를 확인해 주세요.");
  const latitude = Number(field("latitude")), longitude = Number(field("longitude"));
  if (!field("latitude") || !field("longitude") || !isGyeonggiPin({latitude,longitude})) fail("작업장 위치를 지도에서 다시 확인해 주세요. 경기도 작업장 지도 허용 범위 안의 위치를 선택해 주세요.");
  const number = (name: string, max: number) => {
    const raw = field(name), value = Number(raw);
    if (!/^\d+$/.test(raw) || !Number.isSafeInteger(value) || value <= 0 || value > max) fail("일급과 모집 인원은 양의 정수로 입력해 주세요.");
    return value;
  };
  const dates = [...new Set(field("dates").split(",").map(x => x.trim()))].sort();
  if (!dates.length || dates.some(x => !validPostingDate(x))) fail("달력에서 올바른 근무일을 선택해 주세요.");
  const start = field("start"), end = field("end"), rs = field("rs"), re = field("re");
  const time = /^(?:[01]\d|2[0-3]):[0-5]\d$/;
  if (!time.test(start) || !time.test(end) || start >= end || Boolean(rs) !== Boolean(re) || rs && (!time.test(rs) || !time.test(re) || !(start < rs && rs < re && re < end))) fail("같은 날의 시작·종료·휴게 시각을 순서대로 입력해 주세요. 휴게가 없으면 두 칸을 모두 비워 주세요.");
  const experience = field("experience"), benefits = field("benefits");
  const combined = [description, experience ? "[필요 경력]\n" + experience : "", benefits ? "[복리후생·교통 안내]\n" + benefits : ""].filter(Boolean).join("\n\n");
  if (new TextEncoder().encode(combined).length > 65535) fail("작업 내용과 추가 안내의 길이를 줄여 주세요.");
  return Object.freeze({ title, description: combined, cropCode, workGroupId, workLocation, provinceCode, districtCode,
    latitude, longitude, timeZone: "GMT+9", headcount: number("count", 2147483647), dailyWage: number("wage", Number.MAX_SAFE_INTEGER),
    schedules: Object.freeze(dates.map(workDate => Object.freeze({ workDate, plannedStartAt: workDate + "T" + start + ":00",
      plannedEndAt: workDate + "T" + end + ":00", breakStartAt: rs ? workDate + "T" + rs + ":00" : null, breakEndAt: re ? workDate + "T" + re + ":00" : null }))) });
}
