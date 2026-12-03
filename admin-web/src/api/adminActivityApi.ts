import { AdminApiError, adminRequest } from "./adminApi";
export type ActivityScope = "ALL" | "CLAIM" | "WEATHER";
export type ActivityFilters = { scope: ActivityScope; targetId: string; actorId: string; fromDate: string; toDate: string };
export type ActivityEntry = { id: string; scope: "CLAIM" | "WEATHER"; sourceId: number; occurredAt: string; finishedAt: string | null;
  actorId: number | null; actorName: string; action: string; targetId: number; contractId: number | null; targetLabel: string;
  fromStatus: string | null; toStatus: string; reason: string | null; outcome: "SUCCESS" | "RUNNING" | "FAILED" };
export type ActivityPage = { items: ActivityEntry[]; hasMore: boolean; nextCursor: string | null };
const object = (value: unknown): value is Record<string,unknown> => !!value && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value > 0;
const nullableId = (value: unknown) => value === null || id(value);
const string = (value: unknown): value is string => typeof value === "string";
const nullableString = (value: unknown) => value === null || string(value);
const time = (value: unknown): value is string => string(value) && /^\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d(?:\.\d{1,6})?)?\+09:00$/.test(value) && Number.isFinite(Date.parse(value));
const micros = (value: string) => BigInt(Date.parse(value))*1000n + BigInt((value.match(/\.(\d{1,6})/)?.[1] ?? "").padEnd(6,"0").slice(3));
const invalid = () => new AdminApiError("활동 로그 응답을 확인하지 못했어요.");
export async function getActivityLogs(filters: ActivityFilters, cursor: string | null, signal: AbortSignal): Promise<ActivityPage> {
  if (!["ALL","CLAIM","WEATHER"].includes(filters.scope) || [filters.targetId,filters.actorId].some(value=>value !== "" && (!/^[1-9]\d*$/.test(value) || !Number.isSafeInteger(Number(value)))) ||
      [filters.fromDate,filters.toDate].some(value=>value !== "" && (!/^\d{4}-\d\d-\d\d$/.test(value) || !Number.isFinite(Date.parse(value)))) ||
      filters.fromDate && filters.toDate && filters.fromDate > filters.toDate || cursor !== null && !/^[A-Za-z0-9_-]{1,160}$/.test(cursor)) throw new AdminApiError("조회 기간과 대상·담당자 번호를 확인해 주세요.");
  const query = new URLSearchParams({scope:filters.scope,limit:"20"});
  for (const key of ["targetId","actorId","fromDate","toDate"] as const) if (filters[key]) query.set(key,filters[key]);
  if (cursor) query.set("cursor",cursor);
  return adminRequest("admin/activity-logs?"+query, value=>{
    if (!object(value) || !Array.isArray(value.items) || value.items.length>20 || typeof value.hasMore !== "boolean" ||
        (value.hasMore ? !string(value.nextCursor) || !/^[A-Za-z0-9_-]{1,160}$/.test(value.nextCursor) || value.nextCursor===cursor || !value.items.length : value.nextCursor !== null)) throw invalid();
    const seen=new Set<string>(); let previous: ActivityEntry | null = null;
    const items=value.items.map(row=>{
      if (!object(row) || !id(row.sourceId) || (row.scope!=="CLAIM" && row.scope!=="WEATHER") || row.id!==row.scope+":"+row.sourceId || seen.has(String(row.id)) ||
          !time(row.occurredAt) || !(row.finishedAt===null || time(row.finishedAt)) || !nullableId(row.actorId) || !string(row.actorName) || !row.actorName.trim() ||
          !string(row.action) || !row.action || !id(row.targetId) || !nullableId(row.contractId) || !string(row.targetLabel) || !nullableString(row.fromStatus) ||
          !string(row.toStatus) || !row.toStatus || !nullableString(row.reason) || !["SUCCESS","RUNNING","FAILED"].includes(String(row.outcome)) ||
          filters.scope!=="ALL" && row.scope!==filters.scope || filters.targetId && row.targetId!==Number(filters.targetId) || filters.actorId && row.actorId!==Number(filters.actorId)) throw invalid();
      const entry=row as ActivityEntry;
      if(filters.fromDate && entry.occurredAt.slice(0,10)<filters.fromDate || filters.toDate && entry.occurredAt.slice(0,10)>filters.toDate)throw invalid();
      if (entry.finishedAt && micros(entry.finishedAt)<micros(entry.occurredAt)) throw invalid();
      if (previous) {
        const before=micros(previous.occurredAt), current=micros(entry.occurredAt);
        if (before<current || before===current && (previous.scope>entry.scope || previous.scope===entry.scope && previous.sourceId<=entry.sourceId)) throw invalid();
      }
      previous=entry;seen.add(entry.id);return entry;
    });
    return {items,hasMore:value.hasMore,nextCursor:value.nextCursor as string|null};
  },signal);
}
