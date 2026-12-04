import BankingScreen from "./BankingScreen";
import "./WooriBanking.css";

export default function WooriBankingApp({ global, initialHoney = false, onClose, onInsurance, onRegisterSalaryAccount, onPayPremium, onOpenFarm }: {
  onPayPremium?: () => void;
  onOpenFarm?: () => void;
  onRegisterSalaryAccount?: () => void;
  global: boolean;
  initialHoney?: boolean;
  onClose: () => void;
  onInsurance?: (english: boolean) => void;
}) {
  return <div className={global ? "won-imported-onboarding won-global-onboarding" : "won-imported-onboarding"}>
    {!global && <button type="button" className="won-app-picker" onClick={onClose} aria-label="앱 선택 화면으로 돌아가기">‹ 앱 선택</button>}
    <BankingScreen global={global} initialHoney={initialHoney} onInsurance={onInsurance} onRegisterSalaryAccount={onRegisterSalaryAccount} onPayPremium={onPayPremium} onOpenFarm={onOpenFarm} />
  </div>;
}
