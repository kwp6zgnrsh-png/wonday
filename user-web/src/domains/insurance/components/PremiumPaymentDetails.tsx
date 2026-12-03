import { paymentBanks, paymentCardCompanies, paymentWallets } from "../model/premiumPaymentDetails";
import type { PremiumPaymentDetailsValue } from "../model/premiumPaymentDetails";
import type { PaymentMethod } from "../model/insurancePolicies";
import "../styles/PremiumPaymentDetails.css";

export default function PremiumPaymentDetails({ method, value, onChange, premium }: {
  method: Exclude<PaymentMethod, "꿀머니">;
  value: PremiumPaymentDetailsValue;
  onChange: (next: PremiumPaymentDetailsValue) => void;
  premium: number;
}) {
  return <section className="premium-payment-details" aria-label={`${method} 정보`}>
    <div className="premium-payment-details-heading"><h3>{method === "카드 결제" ? "결제 카드 선택" : method === "계좌이체" ? "출금 계좌 선택" : "간편결제 선택"}</h3><span>모의 납입</span></div>
    {method === "카드 결제" ? <>
      <label>카드사<select required name="premium-card-company" value={value.cardCompany} onChange={event => onChange({ ...value, cardCompany: event.target.value })}>
        <option value="">카드사를 선택해 주세요</option>{paymentCardCompanies.map(company => <option key={company}>{company}</option>)}
      </select></label>
      {value.cardCompany && <div className="premium-demo-card" aria-label="체험용 카드"><span>{value.cardCompany}</span><strong>WON DAY</strong><span>•••• •••• •••• 1234</span><small>체험용 카드 · 실제 카드 정보 입력 없음</small></div>}
      <label>결제 방식<select name="premium-installment" value={value.installment} onChange={event => onChange({ ...value, installment: event.target.value })}>
        <option>일시불</option><option value="2개월">2개월 할부 체험</option><option value="3개월">3개월 할부 체험</option>
      </select></label>
      <p className="fine">선택한 카드사의 체험용 카드로 납입을 기록해요.</p>
    </> : method === "계좌이체" ? <>
      <label>은행<select required name="premium-bank" value={value.bank} onChange={event => onChange({ ...value, bank: event.target.value, account: "" })}>
        <option value="">은행을 선택해 주세요</option>{paymentBanks.map(bank => <option key={bank}>{bank}</option>)}
      </select></label>
      <label>출금 계좌<select required name="premium-account" disabled={!value.bank} value={value.account} onChange={event => onChange({ ...value, account: event.target.value })}>
        <option value="">{value.bank ? "체험용 계좌를 선택해 주세요" : "은행을 먼저 선택해 주세요"}</option>
        <option value="salary">급여 계좌 · 1002-•••-123456</option><option value="savings">입출금 계좌 · 1002-•••-654321</option>
      </select></label>
      {value.account && <div className="premium-demo-account"><span className="premium-demo-account-mark" aria-hidden="true">₩</span><div><strong>{value.bank}</strong><p>{value.account === "salary" ? "급여 계좌 · 1002-•••-123456" : "입출금 계좌 · 1002-•••-654321"}</p><small>예금주: 체험 고객</small></div></div>}
      <p className="fine">체험용 계좌이며 MY에 등록한 실제 계좌 정보는 사용하지 않아요.</p>
    </> : <>
      <div className="premium-wallet-options" role="group" aria-label="간편결제 서비스">
        {paymentWallets.map(wallet => <button type="button" key={wallet} aria-pressed={value.wallet === wallet}
          onClick={() => onChange({ ...value, wallet, walletVerified: false })}>{wallet}</button>)}
      </div>
      {value.wallet && <div className="premium-wallet-auth"><strong>{value.wallet}</strong><p>선택한 간편결제로 납입을 준비해 주세요.</p>
        {value.walletVerified ? <p className="premium-wallet-verified" role="status">✓ 체험 인증 완료</p> : <button type="button" className="primary" onClick={() => onChange({ ...value, walletVerified: true })}>체험 인증하기</button>}
      </div>}
      <p className="fine">체험 인증은 외부 앱을 열거나 실제 결제 인증을 요청하지 않아요.</p>
    </>}
    <div className="premium-method-total"><span>{method === "계좌이체" ? "이체할 금액" : "결제할 금액"}</span><strong>{premium.toLocaleString("ko-KR")}원</strong></div>
  </section>;
}
