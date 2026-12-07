import { useState } from 'react';
import { createRoot } from 'react-dom/client';
import BankTransactionNotification from '../../src/domains/banking/BankTransactionNotification';
import { signalBankSession } from '../../src/domains/banking/bankSessionEvents';
import WooriBankingApp from '../../src/domains/banking/WooriBankingApp';
import '../../src/shared/styles/index.css';
import '../../src/app/App.css';

export default function Harness() {
  const [app, setApp] = useState('농업');
  return <div className="studio"><main className="phone">
    <BankTransactionNotification />
    <div className="status-bar">9:41</div>
    <nav style={{ display: 'flex', gap: 12, padding: 20 }}>
      {['농업', '보험', '은행'].map(name => <button key={name} onClick={() => setApp(name)}>{name} 화면</button>)}
      <button onClick={() => signalBankSession('stop')}>세션 종료</button>
    </nav>
    {app === '은행' ? <WooriBankingApp global={false} onClose={() => setApp('농업')} /> :
      <section style={{ padding: 24, background: app === '농업' ? '#e9f5ed' : '#e9f2ff', flex: 1 }}><h1>{app} 서비스</h1></section>}
  </main></div>;
}
createRoot(document.getElementById('root')!).render(<Harness />);
