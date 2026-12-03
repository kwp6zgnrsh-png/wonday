import BankingScreen from "./BankingScreen";
import "./WooriBanking.css";

export default function WooriBankingApp({ global, initialHoney = false, onInsurance, onRegisterSalaryAccount, onPayPremium }: {
  onPayPremium?: () => void;
  onRegisterSalaryAccount?: () => void;
  global: boolean;
  initialHoney?: boolean;
  onClose: () => void;
  onInsurance?: (english: boolean) => void;
}) {
  return <div className="won-imported-onboarding">
    <BankingScreen global={global} initialHoney={initialHoney} onInsurance={onInsurance} onRegisterSalaryAccount={onRegisterSalaryAccount} onPayPremium={onPayPremium} />
  </div>;
}
