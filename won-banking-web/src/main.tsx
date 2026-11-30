import React from 'react'
import ReactDOM from 'react-dom/client'
import App from './App'
import GlobalRegistration from './GlobalRegistration'
import './styles.css'

const isGlobalMode = new URLSearchParams(window.location.search).get('mode') === 'global'

ReactDOM.createRoot(document.getElementById('root')!).render(<React.StrictMode>{isGlobalMode ? <GlobalRegistration /> : <App />}</React.StrictMode>)
