// The insurance server does not expose a member/account API yet.
// Keep the MY card visible without offering an action that the server denies.
export default function InsuranceAccountCard() {
  return <section className="insurance-account-card card" aria-label="MY 계좌">
    <h3>MY 계좌</h3>
    <p className="fine" role="status">계좌 등록 기능을 준비 중이에요.</p>
  </section>;
}
