import { useState } from "react";
import { initialInstallment, paymentMethods } from "./insurancePolicies";
import type { PaymentMethod, Policy } from "./insurancePolicies";

export default function PremiumPaymentForm({ policy, availableHoneyMoney, onConfirm }: {
  policy: Policy;
  availableHoneyMoney: number;
  onConfirm: (method: PaymentMethod, honeyMoney: number) => void;
}) {
  const [method, setMethod] = useState<PaymentMethod | undefined>(policy.paymentMethod);
  const { monthlyPremium, paidInstallments } = policy.installments ?? initialInstallment;
  const [honeyAmount, setHoneyAmount] = useState("");
  const amount = Number(honeyAmount);
  const validHoney = Number.isInteger(amount) && amount > 0 && amount <= Math.min(availableHoneyMoney, monthlyPremium);

  return (
    <form onSubmit={(event) => {
      event.preventDefault();
      if (method && (method !== "꿀머니" || validHoney)) onConfirm(method, method === "꿀머니" ? amount : 0);
    }}>
      <div className="premium-total">
        <div><strong>{policy.name}</strong><p>{paidInstallments + 1}회차 보험료</p></div>
        <strong>{monthlyPremium.toLocaleString("ko-KR")}원</strong>
      </div>
      <fieldset className="payment-options">
        <legend>납입 방법</legend>
        {[...paymentMethods, "꿀머니" as const].map((option) => (
          <label className="check-row" key={option}>
            <input type="radio" name="premium-method" value={option} checked={method === option}
              onChange={() => setMethod(option)} required />
            {option}
          </label>
        ))}
      </fieldset>
      {method === "꿀머니" && (
        <div className="premium-honey">
          <p>사용 가능 꿀머니 <strong>{availableHoneyMoney.toLocaleString("ko-KR")}꿀</strong></p>
          <label htmlFor="premium-honey-amount">사용할 꿀머니</label>
          <input id="premium-honey-amount" type="number" inputMode="numeric" min={1}
            max={Math.min(availableHoneyMoney, monthlyPremium)} step={1} required
            value={honeyAmount} onChange={(event) => setHoneyAmount(event.target.value)}
            placeholder="사용할 금액을 입력해 주세요" />
          <p className="fine">1꿀 = 1원 · 보험료와 보유 잔액 내에서 사용할 수 있어요.</p>
          {validHoney && <p className="fine">꿀머니 {amount.toLocaleString("ko-KR")}꿀 사용 · 남은 {(monthlyPremium - amount).toLocaleString("ko-KR")}원은 계좌이체로 모의 납입해요.</p>}
        </div>
      )}
      <p className="fine">선택한 방법으로 모의 납입을 기록해요.</p>
      <button className="primary" disabled={!method || (method === "꿀머니" && !validHoney)}>선택한 방법으로 모의 납입</button>
    </form>
  );
}
