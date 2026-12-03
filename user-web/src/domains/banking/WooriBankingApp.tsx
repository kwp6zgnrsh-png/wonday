import BankingScreen from "./BankingScreen";
import "./WooriBanking.css";

export default function WooriBankingApp({ global, initialHoney = false, onClose, onInsurance, onRegisterSalaryAccount, onPayPremium }: {
  onPayPremium?: () => void;
  onRegisterSalaryAccount?: () => void;
  global: boolean;
  initialHoney?: boolean;
  onClose: () => void;
  onInsurance?: (english: boolean) => void;
}) {
  return <div className="won-imported-onboarding">
    <div className="won-imported-toolbar">
      <button type="button" onClick={onClose}>‹ 앱 선택 화면</button>
      <span>{global ? "우리WON글로벌 · 이용 등록 체험" : "우리WON뱅킹 · 이용 등록 체험"}</span>
    </div>
    <BankingScreen global={global} initialHoney={initialHoney} onInsurance={onInsurance} onRegisterSalaryAccount={onRegisterSalaryAccount} onPayPremium={onPayPremium} />
  </div>;
}
