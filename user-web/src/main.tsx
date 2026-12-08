import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './shared/styles/index.css'
import App from './app/App.tsx'

async function start() {
  if (new URLSearchParams(location.search).has('autoDemoFrame')) {
    const { installDemoEnvironment } = await import('./app/demo/demoEnvironment');
    installDemoEnvironment();
  }
  createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>);
}
void start();
