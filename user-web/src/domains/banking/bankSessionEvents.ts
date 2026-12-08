// 앱 화면이 교체되어도 공통 알림 연결은 유지한다. 인증 정보는 이벤트에 싣지 않는다.
export const bankSessionEvent = 'wonday:bank-session';
export const bankNotificationEvent = 'wonday:bank-notifications-changed';
export const bankTransactionEvent = 'wonday:bank-transactions-changed';
export function signalBankTransactions() { window.dispatchEvent(new Event(bankTransactionEvent)); }
export function signalBankNotifications() { window.dispatchEvent(new Event(bankNotificationEvent)); }
export function signalBankSession(state: 'check' | 'stop') {
  window.dispatchEvent(new CustomEvent(bankSessionEvent, { detail: state }));
}

export const bankHoneyEvent = 'wonday:bank-honey-changed';
export function signalBankHoney() { window.dispatchEvent(new Event(bankHoneyEvent)); }
