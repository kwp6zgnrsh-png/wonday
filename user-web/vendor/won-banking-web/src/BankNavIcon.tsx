export default function BankNavIcon({kind}:{kind:string}) {
 return <svg className="bank-nav-icon" viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
 {kind==='bag'&&<><path d="M8 4h16a4 4 0 0 1 4 4l.6 17a3 3 0 0 1-3 3H6.4a3 3 0 0 1-3-3L4 8a4 4 0 0 1 4-4Z"/><path d="M12 10v2a4 4 0 0 0 8 0v-2"/></>}
 {kind==='pie'&&<><path d="M12 4a12 12 0 1 0 16 16"/><path d="M17 2v12h12A16 16 0 0 0 17 2Z"/></>}
 {kind==='home'&&<><path className="bank-nav-house" d="M4 12a3 3 0 0 1 1.4-2.5l9-5.7a3 3 0 0 1 3.2 0l9 5.7A3 3 0 0 1 28 12v14a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3Z"/><circle className="bank-nav-home-dot" cx="16" cy="17" r="1.8" stroke="none" fill="currentColor"/></>}
 {kind==='chart'&&<><rect x="4" y="4" width="24" height="24" rx="3.5"/><path d="m8 20 6-6 5 4 6-6"/></>}
 {kind==='gift'&&<><path d="m3 28 1-9C5 9 11 7 16 7s11 2 12 12l1 9M12 7l-1-5m9 5 1-5"/><circle cx="11" cy="2" r="1.8" fill="currentColor" stroke="none"/><circle cx="21" cy="2" r="1.8" fill="currentColor" stroke="none"/><circle cx="11" cy="18" r="1.1" fill="currentColor" stroke="none"/><circle cx="21" cy="18" r="1.1" fill="currentColor" stroke="none"/><path d="M12 22q4 4 8 0" strokeWidth="1.8"/></>}
 </svg>
}
