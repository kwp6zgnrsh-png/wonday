import type { JobState, Tone } from "../demo/types";
import { stations } from "../demo/stations";

export const jobLabels: Record<JobState, { label: string; tone: Tone }> = {
  FAILED: { label: "수집 실패", tone: "red" },
  RUNNING: { label: "수집 중", tone: "blue" },
  SUCCEEDED: { label: "원본 수집 완료", tone: "green" },
};
const dateFormatter = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});
export const timeFormatter = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});
export const dateTime = (value: string) =>
  Number.isFinite(Date.parse(value)) ? dateFormatter.format(new Date(value)) : "—";
export const money = (value: number) => value.toLocaleString("ko-KR") + "원";
export const stationFor = (code: string | null) =>
  stations.find((station) => station.code === code);
export const stationName = (code: string) => stationFor(code)?.name ?? code;
