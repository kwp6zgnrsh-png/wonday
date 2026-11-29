export type Page =
  | "dashboard"
  | "customers"
  | "contracts"
  | "claims"
  | "payments"
  | "weather"
  | "stations";
export type Tone = "blue" | "green" | "amber" | "red" | "neutral";
export type Preparation =
  "READY" | "MISSING_WEATHER" | "MISSING_COORDINATES" | "MISSING_VALUES";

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
  status: "REVIEWING";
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
  reason: "RAIN" | "WIND" | "HEAT";
  reasonDetail: string;
  stationCode: string | null;
  distanceMeters: number | null;
  preparation: Preparation;
}

export type JobState = "FAILED" | "RUNNING" | "SUCCEEDED";
export interface CollectionAttempt {
  number: number;
  trigger: "MANUAL" | "RETRY";
  state: JobState;
  startedAt: string;
  errorCode: string | null;
}
export interface CollectionJob {
  id: number;
  stationCode: string;
  date: string;
  state: JobState;
  updatedAt: string;
  observationCount: number | null;
  errorCode: string | null;
  attempts: CollectionAttempt[];
}
