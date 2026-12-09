import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './shared/styles/index.css'
import App from './app/App.tsx'

async function start() {
  const root = createRoot(document.getElementById('root')!);
  let revision = 0;
  if (new URLSearchParams(location.search).has('autoDemoFrame')) {
    const { installDemoEnvironment } = await import('./app/demo/demoEnvironment');
    const reset = installDemoEnvironment();
    window.addEventListener('message', event => {
      if (event.origin !== location.origin || event.source !== window.parent || event.data?.type !== 'wonday-demo-reset') return;
      const {run, role, startApp, resetBackend} = event.data;
      if (!Number.isSafeInteger(run) || run < 0 || !['WORKER','EMPLOYER'].includes(role) || !['farm','insurance','banking'].includes(startApp) || typeof resetBackend !== 'boolean') return;
      delete document.documentElement.dataset.autoDemoReady;
      const url = new URL(location.href); url.searchParams.set('run', String(run));
      history.replaceState(null, '', url);
      reset(role, startApp, resetBackend);
      root.render(<StrictMode><App key={++revision} /></StrictMode>);
    });
  }
  root.render(<StrictMode><App /></StrictMode>);
}
void start();
