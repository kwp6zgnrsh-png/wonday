// Explain unfinished actions on hover without intercepting clicks.
export function installUnavailableBankingActions(root:HTMLElement) {
 const selectors=[
  '.bank-header-actions button:not([aria-label="전체메뉴"])',
  '.bank-scene-controls button:first-child','.bank-account-copy','.bank-account-top>button',
  '.bank-money>button:not(.bank-balance-history)','.bank-salary','.bank-all-accounts',
  '.bank-event','.bank-recommend button','.bank-group-carousel button','.bank-notice',
  '.bank-bottom-nav button:not(:nth-child(3))','.transaction-manage','.transaction-actions button',
  '.honey-screen>.honey-tabs button','.honey-screen>.honey-scroll button',
  '.bank-menu-settings','.bank-menu-recent-heading button','.bank-menu-shortcuts button','.bank-menu-featured button',
 ].join(',')
 const available=(button:Element)=>{
  if(button.closest('.honey-screen')){
   if(button.matches('.honey-tabs button'))return ['꿀 Pick','보험'].includes(button.textContent?.trim()||'')
   return button.matches('.honey-attention,.honey-tip,.honey-group-offer-tabs button,.honey-campaign-controls button,[aria-label="WONDAY 보험 가입하기"],[aria-label="우리은행 급여 계좌 등록하기"],.honey-wonday-payment button,[data-banking-available]')
  }
  return button.matches('.bank-menu-honey-link,.bank-all-accounts,.bank-account-copy,.bank-scene-controls button:first-child,.bank-account-top>button,[data-banking-available]')||['우리WON데이보험','이체내역조회','꿀머니','입출금/예금/적금','즉시/예약이체','알림','전체계좌조회'].some(label=>button.textContent?.replace(/\s/g,'').includes(label))
 }
 const refresh=()=>{
  root.querySelectorAll(selectors+',.bank-menu-section button,.bank-menu-recent>div>button:first-child').forEach(button=>{
   if(available(button)){
    button.removeAttribute('data-banking-unavailable');button.removeAttribute('aria-disabled')
    if(button.getAttribute('title')==='준비 중인 기능입니다')button.removeAttribute('title')
    return
   }
   button.removeAttribute('aria-disabled');button.removeAttribute('title');button.setAttribute('data-banking-unavailable','')
  })
 }
 const previousPosition=root.style.position
 if(!previousPosition)root.style.position='relative'
 const tip=root.ownerDocument.createElement('div');tip.className='banking-unavailable-tooltip';tip.setAttribute('role','tooltip');tip.id='banking-unavailable-tooltip';tip.textContent='준비 중인 기능입니다';tip.hidden=true
 let active:Element|null=null
 const hide=()=>{if(active){const ids=(active.getAttribute('aria-describedby')||'').split(' ').filter(id=>id&&id!==tip.id);if(ids.length)active.setAttribute('aria-describedby',ids.join(' '));else active.removeAttribute('aria-describedby')}active=null;tip.hidden=true}
 const show=(event:Event)=>{
  const button=event.target instanceof Element?event.target.closest('[data-banking-unavailable]'):null
  if(!button||!root.contains(button)||available(button)){hide();return}
  if(button===active)return
  hide();active=button
  if(!tip.isConnected)root.append(tip)
  button.setAttribute('aria-describedby',[button.getAttribute('aria-describedby'),tip.id].filter(Boolean).join(' '))
  const hint=root.querySelector('.bank-scroll-hint')
  if(hint){
   const bounds=root.getBoundingClientRect(),rect=hint.getBoundingClientRect()
   tip.style.top='auto';tip.style.bottom=Math.max(16,bounds.bottom-rect.top+10)+'px'
  }else{tip.style.top='auto';tip.style.bottom='104px'}
  tip.hidden=false
 }
 let clickTimer:ReturnType<typeof setTimeout>|undefined
 const clickNotice=(event:Event)=>{
  const button=event.target instanceof Element?event.target.closest('.honey-deposit'):null
  if(!button||!root.contains(button))return
  event.preventDefault();event.stopImmediatePropagation();show(event)
  clearTimeout(clickTimer);clickTimer=setTimeout(hide,2400)
 }
 root.addEventListener('click',clickNotice,true)
 const leave=(event:Event)=>{const next=(event as MouseEvent).relatedTarget;if(active&&next instanceof Node&&active.contains(next))return;hide()}
 const escape=(event:KeyboardEvent)=>{if(event.key==='Escape')hide()}
 root.addEventListener('pointerover',show);root.addEventListener('pointerout',leave);root.addEventListener('focusin',show);root.addEventListener('focusout',hide);root.addEventListener('scroll',hide,true);root.addEventListener('keydown',escape)
 const observer=new MutationObserver(()=>{refresh();if(active&&!root.contains(active))hide()})
 observer.observe(root,{childList:true,subtree:true});refresh()
 return ()=>{clearTimeout(clickTimer);root.removeEventListener('click',clickNotice,true);observer.disconnect();hide();tip.remove();root.style.position=previousPosition;root.removeEventListener('pointerover',show);root.removeEventListener('pointerout',leave);root.removeEventListener('focusin',show);root.removeEventListener('focusout',hide);root.removeEventListener('scroll',hide,true);root.removeEventListener('keydown',escape)}
}
