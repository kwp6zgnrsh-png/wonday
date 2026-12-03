import { useRef, useState } from "react";
import { initialInstallment, paymentMethods } from "../model/insurancePolicies";
import type { PaymentMethod, Policy } from "../model/insurancePolicies";
import PremiumPaymentDetails from "./PremiumPaymentDetails";
import { emptyPaymentDetails, paymentDetailsReady } from "../model/paymentDetailsModel";

export default function PremiumPaymentForm({ policy, availableHoneyMoney, onConfirm, onRegisterSalaryAccount }: {
  policy: Policy;
  availableHoneyMoney: number;
  onRegisterSalaryAccount: () => void;
  onConfirm: (method: PaymentMethod, honeyMoney: number) => void | Promise<void>;
}) {
  const submitted = useRef(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [method, setMethod] = useState<PaymentMethod | undefined>(undefined);
  const { monthlyPremium, paidInstallments } = policy.installments ?? initialInstallment;
  const [honeyAmount, setHoneyAmount] = useState("");
  const [details, setDetails] = useState(emptyPaymentDetails);
  const amount = Number(honeyAmount);
  const validHoney = Number.isInteger(amount) && amount > 0 && amount <= Math.min(availableHoneyMoney, monthlyPremium);
  const ready = method === "꿀머니" ? validHoney : paymentDetailsReady(method, details);

  return (
    <form aria-busy={busy} onSubmit={async (event) => {
      event.preventDefault();
      if (!method || !ready || submitted.current) return;
      submitted.current = true;
      setBusy(true); setError("");
      try {
        await onConfirm(method, method === "꿀머니" ? amount : 0);
      } catch {
        submitted.current = false; setBusy(false);
        setError("납입을 완료하지 못했어요. 다시 시도해 주세요.");
      }
    }}>
      <div className="premium-total">
        <div><strong>{policy.name}</strong><p>{paidInstallments + 1}회차 보험료</p></div>
        <strong>{monthlyPremium.toLocaleString("ko-KR")}원</strong>
      </div>
      <fieldset className="payment-options" disabled={busy}>
        <legend>납입 방법</legend>
        {["꿀머니" as const, ...paymentMethods].map((option) => (
          <div key={option}>
          <div className={option === "꿀머니" ? "premium-honey-option" : ["자동이체", "계좌이체"].includes(option) ? "premium-honey-option premium-bank-option" : undefined}>
          <label className="check-row">
            <input type="radio" name="premium-method" value={option} checked={method === option}
              onChange={() => { setMethod(option); setDetails(emptyPaymentDetails); }} required />
            {option}
          </label>
          {option === "꿀머니" && <p className="fine premium-honey-note"><a href="#salary-account-registration" onClick={(event) => { event.preventDefault(); onRegisterSalaryAccount(); }}>도농인력중개플랫폼</a>에서 우리은행 계좌를 급여 수령계좌로<br />한 달에 100만 원, 6개월 이상 수령 시, 꿀머니 리워드 지급</p>}
          {option === "자동이체" && <p className="fine premium-honey-note">우리은행으로 3개월 이상 보험료 자동이체 시, 꿀머니 리워드 지급</p>}
          {option === "계좌이체" && <p className="fine premium-honey-note">우리은행으로 3개월 이상 보험료 결제 시, 꿀머니 리워드 지급</p>}
          </div>
      {option === "꿀머니" && method === "꿀머니" && (
        <div className="premium-honey">
          <label className="premium-honey-balance" htmlFor="premium-honey-amount"><span>사용 가능 꿀머니</span><strong>{availableHoneyMoney.toLocaleString("ko-KR")}꿀</strong></label>
          <input id="premium-honey-amount" aria-label="사용할 꿀머니" type="number" inputMode="numeric" min={1}
            max={Math.min(availableHoneyMoney, monthlyPremium)} step={1} required
            value={honeyAmount} onChange={(event) => setHoneyAmount(event.target.value)}
            placeholder="사용할 금액을 입력해 주세요" />
          <button type="button" className="primary premium-honey-fill" disabled={availableHoneyMoney <= 0}
            onClick={() => setHoneyAmount(String(Math.min(availableHoneyMoney, monthlyPremium)))}>
            {availableHoneyMoney >= monthlyPremium ? "보험료만큼 사용" : "보유 꿀머니 전액 사용"}
          </button>
          <p className="fine">1꿀 = 1원 · 보험료와 보유 잔액 내에서 사용할 수 있어요.</p>
          {validHoney && <p className="fine">꿀머니 {amount.toLocaleString("ko-KR")}꿀 사용 · 남은 {(monthlyPremium - amount).toLocaleString("ko-KR")}원은 계좌이체로 모의 납입해요.</p>}
        </div>
      )}
      {option !== "꿀머니" && method === option && <PremiumPaymentDetails method={option} value={details} onChange={setDetails} premium={monthlyPremium} />}
          </div>
        ))}
      </fieldset>
      <p className="fine">선택한 방법으로 모의 납입을 기록해요. 실제 결제나 출금은 이루어지지 않아요.</p>
      {error && <p role="alert">{error}</p>}
      <button className="primary" disabled={!ready || busy}>선택한 방법으로 모의 납입</button>
    </form>
  );
}
