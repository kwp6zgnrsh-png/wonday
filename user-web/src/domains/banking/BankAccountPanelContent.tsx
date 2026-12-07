import { useBankingSession } from './BankingSessionContext';

// 이미 존재하는 홈 안내 패널에 계좌 데이터를 채운다. 별도 화면이나 라우트는 만들지 않는다.
export default function BankAccountPanelContent({ title, english = false, onClose, onOpenAccount }: {
  title: string; english?: boolean; onClose: () => void; onOpenAccount?: () => void;
}) {
  const bank = useBankingSession();
  const accountPanel = ['전체계좌보기', '홈 계좌 설정', '계좌 정보', '계좌 관리', '전체계좌조회',
    '전체계좌 조회', 'All Accounts', 'Account Inquiry / Management', 'Profile', '프로필'].includes(title);
  const text = (ko: string, en: string) => english ? en : ko;
  if (!accountPanel) return <p>{text('이 기능은 아직 연결되지 않았어요.', 'This feature is not connected yet.')}</p>;
  return <div className="bank-live-accounts">
    <p>{bank.customer?.name}</p>
    {!bank.accountsReady ? <p>{text('계좌 정보를 불러오지 못했어요.', 'Could not load accounts.')}</p> : !bank.accounts.length ?
      <p>{text('개설된 계좌가 없어요.', 'No accounts have been opened.')}</p> : bank.accounts.map(account =>
        <button key={account.accountRef} type="button" aria-pressed={bank.account?.accountRef === account.accountRef}
          onClick={() => { bank.selectAccount(account.accountRef); onClose(); }}>
          <span>{account.bankCode} · {account.maskedAccountNumber}</span>
          <strong>{account.balance.toLocaleString(english ? 'en-US' : 'ko-KR')} {account.currency}</strong>
          <small>{account.status}</small>
        </button>)}
    <button type="button" onClick={() => void bank.refresh()}>{text('계좌 새로고침', 'Refresh accounts')}</button>
    {onOpenAccount && <button type="button" data-banking-available onClick={onOpenAccount}>{text('입출금통장 개설하기', 'Open a deposit account')}</button>}
  </div>;
}
