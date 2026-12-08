import { useCallback, useEffect, useRef, useState } from "react";
import { AdminApiError } from "../api/adminApi";
import { getAssessmentJob, requestAssessment } from "../api/adminAssessmentApi";
import type { ReviewCase } from "../demo/workflow";

// 위험지수 재요청과 계산 진행 확인. 화면 진입만으로 계산을 요청하지 않고, 진행 중인 요청(서버 자동 요청 포함)만 조회한다.
export const ASSESSMENT_POLL_MS = 3_000;
// 약 2분 동안 결과가 없으면 자동 조회를 멈추고 안내한다.
export const ASSESSMENT_POLL_LIMIT = 40;

export type AssessmentState = {
  claimId: number | null;
  // 재요청 버튼 노출 여부(계산 기능이 켜진 서버 접수의 심사 대기 단계)
  available: boolean;
  running: boolean;
  slow: boolean;
  message: string | null;
  request: () => void;
};
type Denied = (error: AdminApiError) => void;
type Tracking = { claimId: number; requestId: string };
type Outcome = { claimId: number; requestId: string; kind: "done" | "slow" | "error"; message: string | null };

const failedMessage = (status: string, errorCode: string | null) => status === "PENDING"
  ? `기상 자료가 부족해 위험지수를 계산하지 못했어요${errorCode ? ` (${errorCode})` : ""}. 관측 자료를 확인한 뒤 다시 요청해 주세요.`
  : status === "FAILED"
  ? `계산이 실패했어요${errorCode ? ` (${errorCode})` : ""}. 다시 요청해 주세요.`
  : status === "CANCELLED" ? "계산 요청이 취소됐어요." : status === "REJECTED" ? "워커가 계산 요청을 거절했어요. 기상 자료를 확인해 주세요." : null;

export function useClaimAssessment(item: ReviewCase | undefined, adminId: number, onDenied: Denied, onSettled: () => void): AssessmentState {
  const claimId = item?.serverRecord ? item.claim.id : null;
  const assessment = item?.source?.assessment;
  const available = claimId !== null && item?.stage === "REVIEWING" && assessment?.enabled === true;
  const [local, setLocal] = useState<Tracking | null>(null);
  const [posting, setPosting] = useState<number | null>(null);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  const [notice, setNotice] = useState<{ claimId: number; message: string } | null>(null);
  // 응답을 받지 못한 요청은 같은 키로 다시 보내 중복 계산을 막는다.
  const pendingKey = useRef<{ claimId: number; key: string } | null>(null);
  const callbacks = useRef({ onDenied, onSettled });
  useEffect(() => { callbacks.current = { onDenied, onSettled }; }, [onDenied, onSettled]);

  const latest = assessment?.latest;
  const serverRunning = latest?.status === "REQUESTED" ? latest.requestId : null;
  const ownLocal = local?.claimId === claimId ? local.requestId : null;
  const candidate = ownLocal ?? serverRunning;
  // 이미 끝난(또는 자동 조회를 멈춘) 요청은 상세가 아직 예전 상태여도 다시 조회하지 않는다.
  const tracked = claimId !== null && candidate && !(outcome?.claimId === claimId && outcome.requestId === candidate) ? candidate : null;

  useEffect(() => {
    if (claimId === null || tracked === null) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    let polls = 0;
    const run = () => {
      void getAssessmentJob(tracked, claimId, controller.signal).then(job => {
        if (controller.signal.aborted) return;
        if (job.status === "REQUESTED") {
          if (polls >= ASSESSMENT_POLL_LIMIT) { setOutcome({ claimId, requestId: tracked, kind: "slow", message: null }); return; }
          polls += 1; timer = globalThis.setTimeout(run, ASSESSMENT_POLL_MS); return;
        }
        setOutcome({ claimId, requestId: tracked, kind: "done", message: failedMessage(job.status, job.errorCode) });
        setLocal(null);
        // 계산이 끝나면 접수 상세를 다시 읽어 새 점수·산정액·승인 가능 여부를 서버 기준으로 보여 준다.
        callbacks.current.onSettled();
      }).catch(failure => {
        if (controller.signal.aborted) return;
        const error = failure instanceof AdminApiError ? failure : new AdminApiError("계산 상태를 확인하지 못했어요. 새로고침해 주세요.");
        if (error.status === 401 || error.status === 403) callbacks.current.onDenied(error);
        setOutcome({ claimId, requestId: tracked, kind: "error", message: error.message });
      });
    };
    timer = globalThis.setTimeout(run, ASSESSMENT_POLL_MS);
    return () => { controller.abort(); if (timer !== undefined) globalThis.clearTimeout(timer); };
  }, [claimId, tracked]);

  // 접수를 옮기거나 화면을 떠나면 진행 중인 요청 전송을 버린다.
  const postController = useRef<AbortController | null>(null);
  useEffect(() => () => postController.current?.abort(), [claimId]);

  const request = useCallback(() => {
    if (claimId === null || !available || posting === claimId || tracked !== null) return;
    const key = pendingKey.current?.claimId === claimId ? pendingKey.current.key : crypto.randomUUID();
    pendingKey.current = { claimId, key };
    const controller = new AbortController();
    postController.current?.abort();
    postController.current = controller;
    setPosting(claimId); setNotice(null);
    void requestAssessment(claimId, adminId, key, controller.signal).then(job => {
      pendingKey.current = null;
      if (controller.signal.aborted) return;
      setPosting(null);
      if (job.status === "REQUESTED") { setLocal({ claimId, requestId: job.requestId }); return; }
      // 같은 키의 재처리 응답이 이미 끝난 요청이면 상세만 다시 읽는다.
      setOutcome({ claimId, requestId: job.requestId, kind: "done", message: failedMessage(job.status, job.errorCode) });
      callbacks.current.onSettled();
    }).catch(failure => {
      if (controller.signal.aborted) return;
      setPosting(null);
      const error = failure instanceof AdminApiError ? failure : new AdminApiError("계산 요청 결과를 확인하지 못했어요. 다시 시도해 주세요.");
      // 서버가 응답한 거절은 요청이 만들어지지 않은 것이므로 다음 시도는 새 키를 쓴다.
      if (error.status !== null) pendingKey.current = null;
      if (error.status === 401 || error.status === 403) { callbacks.current.onDenied(error); return; }
      setNotice({ claimId, message: error.message });
      // 이미 계산 중이면 상세를 다시 읽어 진행 중인 요청을 이어서 확인한다.
      if (error.code === "ASSESSMENT_ALREADY_REQUESTED") callbacks.current.onSettled();
    });
  }, [adminId, available, claimId, posting, tracked]);

  const own = (value: { claimId: number } | null) => value !== null && value.claimId === claimId;
  const running = claimId !== null && (posting === claimId || tracked !== null);
  const slow = !running && own(outcome) && outcome?.kind === "slow" && outcome.requestId === candidate;
  const message = running ? null : slow ? "계산이 길어지고 있어요. 잠시 뒤 새로고침해 결과를 확인해 주세요."
    : own(notice) ? notice!.message : own(outcome) && outcome!.requestId === latest?.requestId ? outcome!.message : null;
  return { claimId, available, running, slow, message, request };
}
