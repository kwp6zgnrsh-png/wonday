// 브라우저의 기본 시간대·현재 시각을 쓰지 않는다. API 비교는 마이크로초를 보존한다.
function epoch(year: number, month: number, day: number, hour: number, minute: number, second: number): number | null {
  if (year < 0 || year > 9999 || month < 1 || month > 12 || day < 1 || day > 31 || hour < 0 || hour > 23 || minute < 0 || minute > 59 || second < 0 || second > 59) return null;
  const value = new Date(0); value.setUTCFullYear(year, month - 1, day); value.setUTCHours(hour, minute, second, 0);
  if (value.getUTCFullYear() !== year || value.getUTCMonth() !== month - 1 || value.getUTCDate() !== day) return null;
  return value.getTime();
}

export function earlyEndMicros(value: unknown): bigint | null {
  if (typeof value !== "string") return null;
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,6}))?)?(Z|([+-])(\d{2}):(\d{2}))$/.exec(value);
  if (!m) return null;
  const local = epoch(+m[1], +m[2], +m[3], +m[4], +m[5], +(m[6] ?? 0));
  const hours = +(m[10] ?? 0), minutes = +(m[11] ?? 0);
  if (local === null || hours > 18 || minutes > 59 || hours === 18 && minutes !== 0) return null;
  const offset = (hours * 60 + minutes) * (m[9] === "-" ? -1 : 1);
  return BigInt(local - offset * 60000) * 1000n + BigInt((m[7] ?? "").padEnd(6, "0"));
}

function fixedOffset(zone: string): number | null {
  if (["Z", "UTC", "GMT", "UT"].includes(zone)) return 0;
  const m = /^(?:(?:GMT|UTC|UT))?([+-])(\d{1,2})(?::?(\d{2}))?$/.exec(zone);
  if (!m) return null;
  const hours = +m[2], minutes = +(m[3] ?? 0);
  if (hours > 18 || minutes > 59 || hours === 18 && minutes !== 0) throw new Error("약정 시간대의 오프셋을 확인해 주세요.");
  return (hours * 60 + minutes) * (m[1] === "-" ? -1 : 1);
}
function formatter(zone: string) {
  try {
    return new Intl.DateTimeFormat("en-CA", { timeZone: zone, calendar: "iso8601", numberingSystem: "latn", hourCycle: "h23",
      year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit" });
  } catch { throw new Error("약정 시간대를 해석할 수 없어요. 시간대 기록을 확인해 주세요."); }
}
const milliseconds = (micros: bigint) => Number(micros >= 0n ? micros / 1000n : (micros - 999n) / 1000n);
function localParts(at: number, zone: string): { date: string; time: string; offset: number } {
  const fixed = fixedOffset(zone);
  if (fixed !== null) {
    const text = new Date(at + fixed * 60000).toISOString();
    return { date: text.slice(0, 10), time: text.slice(11, 19), offset: fixed };
  }
  const p = Object.fromEntries(formatter(zone).formatToParts(new Date(at)).map(part => [part.type, part.value]));
  const local = epoch(+p.year, +p.month, +p.day, +p.hour, +p.minute, +p.second);
  if (local === null) throw new Error("약정 시간대의 날짜를 확인해 주세요.");
  const offset = (local - Math.floor(at / 1000) * 1000) / 60000;
  if (!Number.isInteger(offset) || Math.abs(offset) > 1080) throw new Error("분 단위 오프셋으로 표현할 수 없는 약정 시간대예요.");
  return { date: p.year.padStart(4, "0") + "-" + p.month + "-" + p.day, time: p.hour + ":" + p.minute + ":" + p.second, offset };
}

export function earlyEndDateInZone(value: string, zone: string): string {
  const micros = earlyEndMicros(value);
  if (micros === null || !zone) throw new Error("약정 시각·시간대를 확인해 주세요.");
  return localParts(milliseconds(micros), zone).date;
}

export function localEarlyEndAt(date: string, time: string, zone: string): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(date + "T" + time);
  if (!m || !zone) throw new Error("실제 종료 날짜·시각과 약정 시간대를 확인해 주세요.");
  const local = epoch(+m[1], +m[2], +m[3], +m[4], +m[5], +(m[6] ?? 0));
  if (local === null) throw new Error("유효한 실제 종료 날짜·시각을 입력해 주세요.");
  const canonical = `${m[1]}-${m[2]}-${m[3]}T${m[4]}:${m[5]}:${m[6] ?? "00"}`;
  const fixed = fixedOffset(zone);
  const offsets = fixed === null ? new Set([-48, -24, 0, 24, 48].map(hours => localParts(local + hours * 3600000, zone).offset)) : new Set([fixed]);
  const candidates = [...offsets].filter(offset => {
    const parts = localParts(local - offset * 60000, zone);
    return parts.date + "T" + parts.time === canonical;
  });
  if (candidates.length !== 1) throw new Error("약정 시간대에서 없거나 두 번 존재하는 시각이에요. 종료 시각을 다시 확인해 주세요.");
  const offset = candidates[0], absolute = Math.abs(offset);
  return canonical + (offset < 0 ? "-" : "+") + String(Math.floor(absolute / 60)).padStart(2, "0") + ":" + String(absolute % 60).padStart(2, "0");
}

export function formatEarlyEndAt(value: string | null, zone: string | null): string {
  if (!value) return "기록 확인 필요";
  try {
    const micros = earlyEndMicros(value);
    if (micros === null || !zone) return value + " (시간대 확인 필요)";
    const parts = localParts(milliseconds(micros), zone);
    return parts.date + " " + parts.time + " (" + zone + ")";
  } catch { return value + " (시간대 확인 필요)"; }
}
