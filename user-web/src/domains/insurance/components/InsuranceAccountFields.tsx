import { useState } from "react";
import DemoAccountVerification from "../../../shared/components/DemoAccountVerification";
import { formatSignupAccount, signupBanks } from "../../farm/model/farmSignupForm";

export default function InsuranceAccountFields() {
  const [bank, setBank] = useState("");
  const [number, setNumber] = useState("");
  const [holder, setHolder] = useState("");
  return <fieldset className="insurance-account-fields">
    <legend>계좌 정보</legend>
    <label>은행<select name="bankCode" required value={bank} onChange={event => { setBank(event.target.value); setNumber(value => formatSignupAccount(value, event.target.value)); }}>
      <option value="">은행 선택</option>{signupBanks.map(([code, label]) => <option value={code} key={code}>{label}</option>)}
    </select></label>
    <label>계좌번호<input name="accountNumber" required disabled={!bank} value={number} inputMode="numeric" autoComplete="off" maxLength={40} pattern="[0-9-]{1,40}" placeholder={bank ? "계좌번호 입력" : "은행을 먼저 선택하세요"}
      onChange={event => setNumber(formatSignupAccount(event.target.value, bank))} /></label>
    <label>예금주명<input name="accountHolderName" required value={holder} maxLength={100} autoComplete="off" placeholder="예금주 이름" onChange={event => setHolder(event.target.value)} /></label>
    <DemoAccountVerification key={JSON.stringify([bank, number, holder])} ready={!!bank && /^[0-9]{1,30}$/.test(number.replaceAll("-", "")) && !!holder.trim()} />
  </fieldset>;
}
