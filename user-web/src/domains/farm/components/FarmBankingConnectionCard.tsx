import { useEffect, useId, useState } from 'react';
import type { FarmRole } from '../api/farmAuthApi';
import { useFarmBankingConnection } from '../hooks/useFarmBankingConnection';
import FarmIcon from './FarmIcon';
import FarmOneWonVerification from './FarmOneWonVerification';
import FarmSalaryGrantConnection from './FarmSalaryGrantConnection';

const date = (value: string) => new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(new Date(value));
export default function FarmBankingConnectionCard({ memberId, role, onCheckSession }: { memberId: number; role: FarmRole; onCheckSession: () => void }) {
  const query = useFarmBankingConnection(memberId, role);
  const titleId = useId();
  const [connecting, setConnecting] = useState(false);
  const [notice, setNotice] = useState('');
  const [now, setNow] = useState(Date.now);
  const link = query.data?.memberLink.data;
  const verification = query.data?.verification.data;
  const account = query.data?.salaryAccount.data;
  const deadline = verification?.expiresAt ? Date.parse(verification.expiresAt) : null;
  const accountDeadline = account?.expiresAt ? Date.parse(account.expiresAt) : null;
  const expired = !!account?.expired || accountDeadline !== null && accountDeadline <= now;
  useEffect(() => {
    let disposed = false;
    queueMicrotask(() => { if (!disposed) setNow(Date.now()); });
    return () => { disposed = true; };
  }, [query.data]);
  useEffect(() => {
    const future = [deadline, accountDeadline].filter((v): v is number => v !== null && v > Date.now());
    if (!future.length) return;
    const timer = setTimeout(() => setNow(Date.now()), Math.min(Math.min(...future) - Date.now() + 1, 2_147_483_647));
    return () => clearTimeout(timer);
  }, [deadline, accountDeadline, now]);
  const accessLost = query.error && [401, 403].includes(query.error.status ?? 0);
  const partial = query.data && Object.values(query.data).some(part => part.error);
  return <section className="farm-profile-section farm-banking-connection" aria-labelledby={titleId}>
    <div className="farm-banking-heading"><span className="farm-banking-icon"><FarmIcon name="bank" /></span><div><h3 id={titleId}>원뱅킹 연결</h3><p>{role === 'EMPLOYER' ? '급여를 보낼 출금 계좌의 연결 상태예요.' : '급여를 받을 수령 계좌의 연결 상태예요.'}</p></div></div>
    <div className="farm-banking-card" aria-busy={query.loading}>
      <div className="farm-banking-card-top"><strong>나의 은행 연결</strong><button type="button" className="text-button" disabled={query.loading} onClick={() => void query.refresh()}><FarmIcon name="refresh" />새로고침</button></div>
      {query.loading && <p role="status">은행 연결 상태를 확인하고 있어요.</p>}
      {query.error && <div role="alert"><p>{query.error.message}</p><button type="button" className="secondary" onClick={accessLost ? onCheckSession : () => void query.refresh()}>{accessLost ? '로그인 상태 확인' : '다시 조회'}</button></div>}
      {query.data && <><dl className="farm-banking-status-list">
        <div><dt>은행 회원 연결</dt><dd><span className={link?.linked ? 'is-connected' : 'is-pending'}>{!link ? '확인하지 못함' : link.linked ? '연결됨' : '연결 필요'}</span>{link?.linkedAt && <small>{date(link.linkedAt)} 연결</small>}</dd></div>
        <div><dt>1원 인증</dt><dd><span className="is-pending">{!verification ? '확인하지 못함' : !verification.exists ? '진행 중인 인증 없음' : deadline !== null && deadline <= now ? '만료 상태 재확인 필요' : verification.status === 'STARTING' ? '입금 결과 확인 중' : '인증번호 입력 대기'}</span>{verification?.exists && verification.expiresAt && <small>{date(verification.expiresAt)}까지</small>}</dd></div>
        <div><dt>{role === 'EMPLOYER' ? '급여 출금 계좌' : '급여 수령 계좌'}</dt><dd><span className={account?.configured && !expired ? 'is-connected' : 'is-pending'}>{!account ? '확인하지 못함' : !account.configured ? '연결 필요' : expired ? '동의 만료' : '연결됨'}</span>{account?.configured && account.verifiedAt && <small>{date(account.verifiedAt)} 확인</small>}</dd></div>
      </dl>{partial && <p className="farm-banking-error" role="alert">일부 연결 상태를 불러오지 못했어요. 새로고침해 주세요.</p>}
      {link && !link.linked && <p className="farm-banking-note">은행 회원 연결과 급여 계좌 연결을 마쳐야 급여를 주고받을 수 있어요.</p>}
      </>}
      {notice && <p className="farm-banking-note" role="status">{notice}</p>}
      {link && verification && !connecting && (verification.exists || !link.linked || account && (!account.configured || expired)) && <button type="button" className="primary farm-bank-connect-button"
        onClick={() => { setNotice(''); setConnecting(true); }}>{verification.exists ? '1원 인증 이어하기' : link.linked ? '급여계좌 연동하기' : '은행과 연동하기'}</button>}
      {connecting && link && verification && (verification.exists || !link.linked) && <FarmOneWonVerification memberId={memberId} role={role}
        current={verification} expired={deadline !== null && deadline <= now}
        onSync={query.refresh} onCancel={() => setConnecting(false)} onCheckSession={onCheckSession}
        onVerified={() => { setConnecting(false); setNotice('본인 계좌 인증과 은행 회원 연결을 완료했어요. 급여를 주고받으려면 계좌 동의 연결이 필요해요.'); void query.refresh(); }} />}
      {connecting && link?.linked && verification && !verification.exists && account && (!account.configured || expired) && <FarmSalaryGrantConnection
        target={{ memberId, role, link, version: account.version }} onCancel={() => setConnecting(false)}
        onRefresh={async () => { setConnecting(false); await query.refresh(); }}
        onConnected={() => { setConnecting(false); setNotice('급여계좌 연동을 완료했어요.'); void query.refresh(); }} />}
    </div>
  </section>;
}
