import { dateTime } from "./presentation";
const statuses: Record<string, string> = { REVIEWING: "심사 중", ON_HOLD: "심사 보류", APPROVED: "승인 · 지급 대기", REJECTED: "미지급", PAID: "지급 완료" };
const reasons: Record<string, string> = { WEATHER: "기상", FARM_CIRCUMSTANCES: "농장 사정", OTHER: "기타", RAIN: "강수", WIND: "강풍", HEAT: "온열" };
const groups: Record<string, string> = { OPEN_FIELD_HARVEST: "노지 수확", OPEN_FIELD_TRANSPLANTING: "노지 정식", OPEN_FIELD_PESTICIDE_SPRAYING: "노지 농약 살포",
  FACILITY_HARVEST: "시설 수확", FACILITY_TRANSPLANTING: "시설 정식", FACILITY_PESTICIDE_SPRAYING: "시설 농약 살포" };
export const claimStatus = (status: string) => Object.hasOwn(statuses, status) ? statuses[status] : `상태 확인 필요 (${status})`;
export const sourceLabel = (source: string) => source === "AUTO" ? "자동 접수" : source === "MANUAL" ? "수동 접수" : source;
export const reasonLabel = (reason: string | null) => reason === null ? "미확보" : Object.hasOwn(reasons, reason) ? reasons[reason] : reason;
export const groupLabel = (group: string | null) => group === null ? "미확보" : Object.hasOwn(groups, group) ? groups[group] : group;
export const claimTime = (value: string | null) => value === null ? "미확보" : dateTime(value) + " (GMT+9)";
