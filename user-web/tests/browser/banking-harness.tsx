import { useState } from 'react';
import { createRoot } from 'react-dom/client';
import WooriBankingApp from '../../src/domains/banking/WooriBankingApp';
import '../../src/shared/styles/index.css';
import '../../src/app/App.css';

export default function Harness() {
  const [closed, setClosed] = useState(false);
  return <div className="studio banking-background"><main className="phone won-phone">
    <div className="status-bar" style={{ flex: '0 0 48px' }}>9:41</div>
    {closed ? <p role="status">앱 선택 화면이 열렸어요</p> : <WooriBankingApp global={new URLSearchParams(location.search).has('global')} initialHoney={new URLSearchParams(location.search).has('honey')} onClose={() => setClosed(true)} />}
  </main></div>;
}
createRoot(document.getElementById('root')!).render(<Harness />);
