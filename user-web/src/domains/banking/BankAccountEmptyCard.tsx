export default function BankAccountEmptyCard({ onOpen }: { onOpen: () => void }) {
  return <section className="bank-account-empty" aria-label="입출금통장 개설 안내">
    <div className="bank-account-empty-copy">
      <span className="bank-account-empty-tag">내 첫 원뱅킹 통장</span>
      <h2>새로운 금융생활을<br/>시작해 보세요</h2>
      <p>입금과 이체, 급여 수령까지<br/>입출금통장 하나로 간편하게</p>
    </div>
    <svg className="bank-account-empty-art" viewBox="0 0 100 112" fill="none" aria-hidden="true">
      <circle cx="54" cy="49" r="42" fill="#E5F2FF"/>
      <rect x="9" y="38" width="70" height="48" rx="12" fill="#A8D5FF" transform="rotate(-12 9 38)"/>
      <rect x="22" y="27" width="70" height="48" rx="12" fill="#2387EF" transform="rotate(10 22 27)"/>
      <path d="m31 44 51 9" stroke="#7CCAFF" strokeWidth="8"/>
      <path d="m32 63 15 3" stroke="white" strokeWidth="4" strokeLinecap="round"/>
      <circle cx="75" cy="83" r="18" fill="white"/>
      <path d="M75 75v16m-8-8h16" stroke="#2585EA" strokeWidth="3.5" strokeLinecap="round"/>
    </svg>
    <button type="button" className="bank-open-account" data-banking-available onClick={onOpen}>
      <span>입출금통장 개설하기</span><svg width="20" height="20" viewBox="0 0 20 20" fill="none" aria-hidden="true"><path d="M4 10h12m-5-5 5 5-5 5" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"/></svg>
    </button>
  </section>;
}
