import InsuranceTermsViewer from "./InsuranceTermsViewer";

export default function WeatherTermsConsent({ serverTerms, onAccepted }: {
  serverTerms: string; onAccepted: (accepted: boolean) => void;
}) {
  return <InsuranceTermsViewer terms={serverTerms} onAccepted={onAccepted}
    name="termsAccepted" required label="보험 가입 약관 확인 및 동의" />;
}