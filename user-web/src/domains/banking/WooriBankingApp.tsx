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
    {global && <button type="button" className="won-app-picker" onClick={onClose} aria-label="앱 선택 화면으로 돌아가기">‹ 앱 선택</button>}
    {!global && <button type="button" className="won-app-exit" onClick={onClose} aria-label="앱 선택 화면으로 돌아가기" title="앱 선택 화면으로 돌아가기">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><rect x="3" y="3" width="6" height="6" rx="1.3"/><rect x="15" y="3" width="6" height="6" rx="1.3"/><rect x="3" y="15" width="6" height="6" rx="1.3"/><rect x="15" y="15" width="6" height="6" rx="1.3"/></svg>
    </button>}
    <BankingScreen global={global} initialHoney={initialHoney} onInsurance={onInsurance} onRegisterSalaryAccount={onRegisterSalaryAccount} onPayPremium={onPayPremium} onOpenFarm={onOpenFarm} />
  </div>;
}
