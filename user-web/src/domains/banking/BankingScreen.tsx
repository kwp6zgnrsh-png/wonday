import { useEffect, useRef } from 'react';
import { mountBanking } from './runtime.js';
import globalIntegrationStyles from './GlobalIntegration.css?inline';
import bankingStyles from './banking.css?inline';
import smsStyles from './FrontendSmsNotification.css?inline';
import jobsStyles from './global-jobs.css?inline';
import honeyStyles from './honey-pick.css?inline';
import historyStyles from './TransferHistory.css?inline';
import notificationGlass from './notificationGlass.css?inline';
import notificationCenterStyles from './BankNotificationCenter.css?inline';

type Props = {
  global: boolean;
  initialHoney: boolean;
  onInsurance?: (english: boolean) => void;
  onRegisterSalaryAccount?: () => void;
  onPayPremium?: () => void;
  onOpenFarm?: () => void;
};

export default function BankingScreen(props: Props) {
  const host = useRef<HTMLDivElement>(null);
  const callbacks = useRef(props);
  useEffect(() => { callbacks.current = props; });
  const { global, initialHoney } = props;
  useEffect(() => {
    const shadow = host.current!.shadowRoot ?? host.current!.attachShadow({ mode: 'open' });
    const style = document.createElement('style');
    style.textContent = `${bankingStyles}\n${globalIntegrationStyles}\n${smsStyles}\n${jobsStyles}\n${honeyStyles}\n${historyStyles}\n${notificationGlass}\n${notificationCenterStyles}\n:host{display:block;height:100%;min-height:0;isolation:isolate;contain:layout paint;container:banking / size}.banking-document{height:100%;margin:0}#root{height:100%;min-height:0}`;
    const body = document.createElement('div');
    body.className = 'banking-document';
    const root = document.createElement('div');
    root.id = 'root';
    body.append(root);
    shadow.replaceChildren(style, body);
    const listeners: (() => void)[] = [];
    const timers = new Set<number>();
    const intervals = new Set<number>();
    const location = new URL(window.location.href);
    location.search = global ? '?mode=global' : initialHoney ? '?view=honey' : '';
    location.hash = '';
    const subscribe = (target: EventTarget, type: string, listener: EventListenerOrEventListenerObject, options?: boolean | AddEventListenerOptions) => {
      target.addEventListener(type, listener, options);
      listeners.push(() => target.removeEventListener(type, listener, options));
    };
    const localDocument = new Proxy(document, {
      get(target, key) {
        if (key === 'body') return body;
        if (key === 'head') return shadow;
        if (key === 'getElementById') return (id: string) => shadow.getElementById(id);
        if (key === 'querySelector') return shadow.querySelector.bind(shadow);
        if (key === 'querySelectorAll') return shadow.querySelectorAll.bind(shadow);
        if (key === 'addEventListener') return (type: string, listener: EventListenerOrEventListenerObject, options?: boolean | AddEventListenerOptions) => subscribe(shadow, type, listener, options);
        if (key === 'removeEventListener') return shadow.removeEventListener.bind(shadow);
        const value = Reflect.get(target, key, target);
        return typeof value === 'function' ? value.bind(target) : value;
      },
    });
    const localWindow = new Proxy(window, {
      get(target, key) {
        if (key === 'document') return localDocument;
        if (key === 'location') return location;
        if (key === 'history') return { replaceState: (_state: unknown, _unused: string, url?: string | URL | null) => { if (url) location.href = new URL(url, location).href; } };
        if (key === 'parent') return { postMessage: (message: { type?: string; english?: boolean }) => {
          if (message.type === 'wonday:open-insurance') callbacks.current.onInsurance?.(message.english === true);
          if (message.type === 'wonday:register-salary-account') callbacks.current.onRegisterSalaryAccount?.();
          if (message.type === 'wonday:pay-premium') callbacks.current.onPayPremium?.();
          if (message.type === 'wonday:open-farm') callbacks.current.onOpenFarm?.();
        } };
        if (key === 'addEventListener') return (type: string, listener: EventListenerOrEventListenerObject, options?: boolean | AddEventListenerOptions) => subscribe(type === 'keydown' ? shadow : window, type, listener, options);
        if (key === 'removeEventListener') return (type: string, listener: EventListenerOrEventListenerObject, options?: boolean | EventListenerOptions) => (type === 'keydown' ? shadow : window).removeEventListener(type, listener, options);
        if (key === 'setTimeout') return (fn: TimerHandler, delay?: number, ...args: unknown[]) => { const id = window.setTimeout(fn, delay, ...args); timers.add(id); return id; };
        if (key === 'setInterval') return (fn: TimerHandler, delay?: number, ...args: unknown[]) => { const id = window.setInterval(fn, delay, ...args); intervals.add(id); return id; };
        const value = Reflect.get(target, key, target);
        return typeof value === 'function' ? value.bind(target) : value;
      },
    });
    const unmount = mountBanking(localDocument, localWindow);
    return () => {
      // A nested React root must unmount after the parent commit completes.
      queueMicrotask(unmount);
      listeners.forEach(remove => remove());
      timers.forEach(id => window.clearTimeout(id));
      intervals.forEach(id => window.clearInterval(id));
      shadow.replaceChildren();
    };
  }, [global, initialHoney]);
  return <div className="won-banking-screen" ref={host} />;
}
