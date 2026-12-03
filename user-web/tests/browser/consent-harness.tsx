import { useState } from 'react';
import { createRoot } from 'react-dom/client';
import { ConsentDocument } from '../../src/domains/insurance/components/PlatformPrivacyConsent';
import '../../src/shared/styles/index.css';
import '../../src/app/App.css';

export default function Harness() {
  const [host, setHost] = useState<HTMLElement | null>(null);
  return <div className="studio insurance"><main className="phone"><button onClick={event => setHost(event.currentTarget.closest('.phone'))}>약관 열기</button>
    {host && <ConsentDocument host={host} onClose={() => setHost(null)} onAgree={() => setHost(null)} document={{ version: 'test-v1', title: '확정 테스트 약관', text: '1. 수집 및 이용\n' + '본문 테스트\n'.repeat(80) + '\n2. 정보 제공\n' + '정보 제공 안내\n'.repeat(80) }} />}
  </main></div>;
}
createRoot(document.getElementById('root')!).render(<Harness />);
