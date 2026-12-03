import type { PlatformLinkStatus } from "../api/insurancePlatformLinkApi";
import { useSalaryRewardCheck } from "../hooks/useSalaryRewardCheck";
import { signupBanks } from "../../farm/model/farmSignupForm";
import { contractTime } from "../model/insuranceContractPresentation";

const banks = new Map<string, string>(signupBanks);
const unavailableReasons: Record<string, string> = {
  FARM_SERVICE_UNAVAILABLE: "농업 플랫폼에 연결하지 못했어요. 잠시 후 다시 확인해 주세요.",
  WORKER_NOT_FOUND: "농업 플랫폼의 근로자 정보를 찾지 못했어요. 연동 정보를 확인해 주세요.",
  INVALID_PLATFORM_RESPONSE: "급여계좌 등록 상태를 확인하지 못했어요. 잠시 후 다시 확인해 주세요.",
  SALARY_ACCOUNT_QUERY_NOT_READY: "급여계좌 조회가 아직 준비되지 않았어요. 나중에 다시 확인해 주세요.",
};
function RewardCheck({ onSessionCheck, onRefreshLink, onSessionExpired }: { onSessionCheck: () => void; onRefreshLink: () => void; onSessionExpired?: () => void }) {
  const reward = useSalaryRewardCheck(onSessionExpired);
  const sessionError = reward.error?.status === 401 || reward.error?.status === 403;
  const linkError = reward.error?.status === 409;
  return <>
    {reward.status === "idle" && <p>농업 플랫폼에 우리은행을 급여계좌로 등록했는지 확인해요.</p>}
    {reward.status === "checking" && <p role="status">리워드 대상 여부를 확인하고 있어요.</p>}
    {reward.status === "error" && <p role="alert">{reward.error.message}</p>}
    {reward.status === "ready" && <div className="salary-reward-result" role="status">
      <h4>{reward.data.result === "ELIGIBLE" ? "리워드 대상" : reward.data.result === "INELIGIBLE" ? "리워드 비대상" : "리워드 확인 불가"}</h4>
      <p>{reward.data.reasonCode === "WOORI_SALARY_ACCOUNT" ? "우리은행 급여계좌가 등록되어 있어요." :
        reward.data.reasonCode === "OTHER_BANK" ? "다른 은행의 급여계좌가 등록되어 있어요." :
        reward.data.reasonCode === "NO_SALARY_ACCOUNT" ? "등록된 급여계좌가 없어요." : unavailableReasons[reward.data.sourceErrorCode!]}</p>
      <dl><dt>등록 은행</dt><dd>{reward.data.registered === null ? "확인 불가" : !reward.data.registered ? "미등록" : banks.get(reward.data.bankCode!) ?? `은행 코드 ${reward.data.bankCode}`}</dd>
        <dt>확인 시각</dt><dd>{contractTime(reward.data.checkedAt)}</dd></dl>
      <p className="fine">표시된 확인 시각 기준의 결과예요.</p>
    </div>}
    {sessionError ? <button type="button" className="primary" onClick={onSessionCheck}>보험 로그인 다시 확인</button> :
      linkError ? <button type="button" className="primary" onClick={onRefreshLink}>농업 연동 확인</button> :
      <button type="button" className="primary" disabled={reward.status === "checking"} onClick={() => { void reward.check(); }}>
        {reward.status === "checking" ? "확인 중…" : reward.error?.outcomeUnknown ? "요청 결과 다시 확인" : reward.status === "idle" ? "리워드 대상 확인" : "리워드 대상 다시 확인"}
      </button>}
  </>;
}
export default function InsuranceSalaryReward({ link, onSessionCheck, onRefreshLink, onSessionExpired }: {
  link: PlatformLinkStatus | null; onSessionCheck: () => void; onRefreshLink: () => void; onSessionExpired?: () => void;
}) {
  return <section className="insurance-salary-reward insurance-my-action-card card" aria-label="급여계좌 연동">
    <h3>급여계좌 연동</h3>
    <p className="fine">대상 여부만 확인하며, 혜택 내용은 추후 안내돼요.</p>
    {link?.linked ? <RewardCheck key={`${link.consentVersion}:${link.consentedAt}`} onSessionCheck={onSessionCheck} onRefreshLink={onRefreshLink} onSessionExpired={onSessionExpired} /> :
      <><p role="status">상단에서 <strong className="salary-link-emphasis">{link ? "농업 계정을" : "농업 계정 연동 상태를"}</strong> {link ? "먼저 연동해 주세요." : "먼저 확인해 주세요."}</p>
        <button type="button" className="primary" onClick={onRefreshLink}>농업 연동 확인</button></>}
  </section>;
}
