import BankHeaderIcon from './BankHeaderIcon';
import { useBankNotificationCount } from './useBankNotificationCount';

export default function BankNotificationBell({ onClick, english = false }: { onClick: () => void; english?: boolean }) {
  const { count, error } = useBankNotificationCount();
  const label = english ? 'Notifications' : '알림';
  return <button className="bank-notification-bell" data-banking-available="true" onClick={onClick}
    aria-label={count === null ? label : `${label}, ${english ? `${count} unread` : `안 읽은 알림 ${count}개`}`}>
    <BankHeaderIcon kind="bell" />
    {count !== null && count > 0 && <span className="bank-notification-badge" aria-hidden="true">{count > 99 ? '99+' : count}</span>}
    {error && <span className="bank-notification-count-error" title={english ? 'Unread count unavailable' : '안 읽은 개수를 확인하지 못했어요'}>!</span>}
  </button>;
}
