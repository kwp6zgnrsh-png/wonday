import { formatMinorMoney } from './fxModel';
import { useEffect, useState } from 'react';
import { BankNotificationConnection } from './BankNotificationConnection';
import type { DepositBanner } from './BankNotificationConnection';
import { bankSessionEvent } from './bankSessionEvents';
import wonIcon from './assets/won-banking-icon.png';
import './BankTransactionNotification.css';
import './notificationGlass.css';

export function BankTransactionBanner({ banner, closing }: { banner: DepositBanner; closing: boolean }) {
  const { notification, maskedAccountNumber, depositorName } = banner;
  const recorded = new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).format(new Date(notification.recordedAt));
  return <aside className={`bank-transaction-notification${closing ? ' is-leaving' : ''}`}
    aria-label="원뱅킹 입출금 알림" role="status" aria-live="polite" aria-atomic="true">
    <img src={wonIcon} alt="" />
    <div className="bank-transaction-notification-copy">
      <div className="bank-transaction-notification-heading"><strong>우리WON뱅킹 입출금알림</strong><span>지금</span></div>
      <p>[{notification.amountSigned > 0 ? '입금' : '출금'}] {formatMinorMoney(notification.amountSigned, notification.currency)}{depositorName ? ` · ${depositorName}` : ''}</p>
      <p className="bank-transaction-notification-meta">{maskedAccountNumber ?? '원뱅킹 계좌'} · {recorded}</p>
    </div>
  </aside>;
}

export default function BankTransactionNotification() {
  const [visible, setVisible] = useState<{ banner: DepositBanner; closing: boolean } | null>(null);
  useEffect(() => {
    const connection = new BankNotificationConnection((banner, closing) => setVisible(banner ? { banner, closing } : null));
    const session = (event: Event) => {
      if ((event as CustomEvent).detail === 'stop') connection.stop();
      else if ((event as CustomEvent).detail === 'check') connection.resume();
    };
    const foreground = () => { if (document.visibilityState !== 'hidden') connection.check(); };
    window.addEventListener(bankSessionEvent, session);
    window.addEventListener('focus', foreground);
    document.addEventListener('visibilitychange', foreground);
    // StrictMode 초기 해제에서는 실제 통신을 시작하지 않는다.
    let disposed = false;
    queueMicrotask(() => { if (!disposed) connection.check(); });
    return () => {
      disposed = true; connection.dispose();
      window.removeEventListener(bankSessionEvent, session);
      window.removeEventListener('focus', foreground);
      document.removeEventListener('visibilitychange', foreground);
    };
  }, []);
  return visible ? <BankTransactionBanner banner={visible.banner} closing={visible.closing} /> : null;
}
