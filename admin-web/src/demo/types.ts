export type Page =
  | "dashboard"
  | "customers"
  | "contracts"
  | "claims"
  | "payments"
  | "weather"
  | "stations"
  | "guide"
  | "activity";
export type Tone = "blue" | "green" | "amber" | "red" | "neutral";
export type Preparation =
  "CHECKING" | "READY" | "MISSING_WEATHER" | "MISSING_COORDINATES" | "MISSING_VALUES";

export interface Station {
  code: string;
  name: string;
  address: string;
  latitude: number;
  longitude: number;
}

export interface Claim {
  id: number;
  memberId: number;
  memberName: string;
  contractId: number;
  assignmentId: number;
  productName: string;
  status: string;
  openedAt: string;
  workDate: string;
  startAt: string;
  endAt: string;
  location: string;
  crop: string;
  workType: string;
  dailyWage: number;
  latitude: number | null;
  longitude: number | null;
  cancelledAt: string;
  reason: "RAIN" | "WIND" | "HEAT" | "OTHER";
  reasonDetail: string;
  stationCode: string | null;
  distanceMeters: number | null;
  preparation: Preparation;
}

export type JobState = "FAILED" | "RUNNING" | "SUCCEEDED";
export interface CollectionAttempt {
  systemRequest?: boolean;
  number: number;
  trigger: "MANUAL" | "RETRY";
  state: JobState;
  startedAt: string;
  errorCode: string | null;
}
export interface CollectionJob {
  attemptsLoading?: boolean;
  collectionLoading?: boolean;
  attemptsError?: string;
  collectionError?: string;
  source?: import("../api/adminWeatherApi").WeatherJob;
  attemptCount?: number;
  stationName?: string;
  id: number;
  stationCode: string;
  date: string;
  state: JobState;
  updatedAt: string;
  observationCount: number | null;
  errorCode: string | null;
  attempts: CollectionAttempt[];
}
