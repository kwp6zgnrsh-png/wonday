export default function BankHeaderIcon({kind}:{kind:string}){
 return <svg className="bank-header-icon" viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
 {kind==='wallet'&&<><path d="M24 4H8a3 3 0 0 0-3 3v19a2 2 0 0 0 2 2h20a2 2 0 0 0 2-2V12a3 3 0 0 0-3-3H8a3 3 0 0 1-3-3"/><circle cx="23" cy="19" r="2" stroke="none" fill="currentColor"/></>}
 {kind==='ai'&&<><path d="M17 4a12 12 0 1 0 6 22l5 1-1-6a12 12 0 0 0 1-6"/><path d="m10 20 3-8 3 8m-5-3h4m5-5v8" strokeWidth="2"/><g stroke="none"><path d="M26 0c2 0 2 4 4 5s3 1 3 3-4 2-5 4-1 3-3 3-2-4-4-5-3-1-3-3 4-2 5-4 1-3 3-3Z" fill="#8870ff"/><path d="M26 0c2 0 2 4 4 5l-5 3Z" fill="#5eafff"/><path d="m25 8 5-3c4 2 4 4-2 7Z" fill="#ad66f4"/><path d="m25 8 3 4c-2 5-4 3-5-2Z" fill="#5939dc"/></g></>}
 {kind==='bell'&&<><path d="M6 23h20c-3-4-4-6-4-12a7 7 0 0 0-14 0c0 6-1 8-4 12Z"/><path d="M12 28q4 3 8 0"/><circle cx="29" cy="3" r="2.6" stroke="none" fill="#e65358"/></>}
 {kind==='menu'&&<path d="M5 8h22M5 16h22M5 24h22"/>}
 </svg>
}
