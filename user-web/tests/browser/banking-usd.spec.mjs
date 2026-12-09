import { randomUUID } from 'node:crypto';
import { test, expect } from '@playwright/test';
import { mockBankingBackend } from './banking-api-fixture.mjs';
import { BANK_ACCOUNT, BANK_CUSTOMER } from '../banking-api-support.mjs';
const USD_REF='61000000-0000-4000-8000-000000000001', USD_NUMBER='1002999988888', RECIPIENT='1002777766666';
async function setup(page,{opened=false,failure='',quoteLifetime=120000,nationality='FOREIGN'}={}) {
  await mockBankingBackend(page,{session:'authenticated'});
  await page.route('https://fonts.googleapis.com/**',r=>r.abort()); await page.route('https://fonts.gstatic.com/**',r=>r.abort());
  let krw=130000,usd=opened?10000:0,attempts=0;
  const quotes=new Map(),results=new Map(),writes=[],calls=[],history=[];
  await page.route('**/api/wonbank/auth/me',r=>r.fulfill({json:{...BANK_CUSTOMER,nationalityType:nationality,identityType:nationality==='FOREIGN'?'FOREIGN_REGISTRATION_NUMBER':'RESIDENT_REGISTRATION_NUMBER'}}));
  await page.route('**/api/wonbank/accounts',r=>r.fulfill({json:[...(opened?[{...BANK_ACCOUNT,accountRef:USD_REF,maskedAccountNumber:'****-***-**8888',currency:'USD',balance:usd}]:[]),{...BANK_ACCOUNT,balance:krw}]}));
  await page.route(`**/api/wonbank/accounts/${USD_REF}/transactions*`,r=>r.fulfill({json:{transactions:history,nextCursor:null,hasNext:false}}));
  await page.route('**/api/wonbank/fx/**',async route=>{
    const request=route.request(),path=new URL(request.url()).pathname.replace('/api/wonbank/fx/','');
    const reply=(status,json)=>route.fulfill({status,json}); calls.push(request.method()+' '+path);
    if(path.startsWith('operations/')) {const result=results.get(path.split('/')[1]);return reply(result?200:404,result??{code:'FX_NOT_FOUND',message:'Not found'});}
    if(path.endsWith('/number'))return reply(200,{accountRef:USD_REF,bankCode:'020',accountNumber:USD_NUMBER});
    const body=request.postDataJSON(); expect(request.headers()['x-csrf-token']).toBe('browser-csrf-test');
    if(path==='quotes') {
      const buy=body.sourceAccountRef===BANK_ACCOUNT.accountRef,debit=buy?Number(body.amount):Math.round(Number(body.amount)*100),credit=buy?Math.floor(debit/13):Math.floor(debit*13);
      const quote={quoteRef:randomUUID(),sourceAccountRef:body.sourceAccountRef,destinationAccountRef:body.destinationAccountRef,sourceCurrency:buy?'KRW':'USD',destinationCurrency:buy?'USD':'KRW',debitAmount:buy?String(debit):(debit/100).toFixed(2),creditAmount:buy?(credit/100).toFixed(2):String(credit),krwPerUsd:'1300.00000000',rateDate:'2026-12-09',expiresAt:new Date(Date.now()+quoteLifetime).toISOString(),fee:'0'};
      quotes.set(quote.quoteRef,quote);return reply(200,quote);
    }
    writes.push({path,body});if(results.has(body.requestRef))return reply(200,results.get(body.requestRef));
    let result;
    if(path==='accounts') {opened=true;result={requestRef:body.requestRef,accountRef:USD_REF,bankCode:'020',maskedAccountNumber:'****-***-**8888',currency:'USD'};}
    else if(path==='exchanges') {
      const q=quotes.get(body.quoteRef);if(!q||Date.parse(q.expiresAt)<=Date.now())return reply(409,{code:'FX_QUOTE_EXPIRED',message:'Expired quote'});
      if(q.sourceCurrency==='KRW'){krw-=Number(q.debitAmount);usd+=Math.round(Number(q.creditAmount)*100);}else{usd-=Math.round(Number(q.debitAmount)*100);krw+=Number(q.creditAmount);}
      result={requestRef:body.requestRef,transactionRef:randomUUID(),kind:'EXCHANGE',sourceAccountRef:q.sourceAccountRef,destinationLastFour:q.destinationCurrency==='USD'?'8888':'4321',sourceCurrency:q.sourceCurrency,destinationCurrency:q.destinationCurrency,debitAmount:q.debitAmount,creditAmount:q.creditAmount,quoteRef:q.quoteRef,completedAt:new Date().toISOString()};
      history.unshift({entryId:100+history.length,transactionRef:result.transactionRef,transactionType:'FX_EXCHANGE',amountSigned:q.sourceCurrency==='KRW'?Math.round(Number(q.creditAmount)*100):-Math.round(Number(q.debitAmount)*100),currency:'USD',depositorName:'원뱅킹 환전',recordedAt:result.completedAt});
    }else if(path==='transfers') {
      attempts++;if(failure==='pending'&&attempts===1)return reply(503,{code:'FX_UNAVAILABLE'});
      usd-=Math.round(Number(body.amount)*100);
      result={requestRef:body.requestRef,transactionRef:randomUUID(),kind:'USD_TRANSFER',sourceAccountRef:USD_REF,destinationLastFour:body.destinationAccountNumber.slice(-4),sourceCurrency:'USD',destinationCurrency:'USD',debitAmount:Number(body.amount).toFixed(2),creditAmount:Number(body.amount).toFixed(2),quoteRef:null,completedAt:new Date().toISOString()};
      history.unshift({entryId:100+history.length,transactionRef:result.transactionRef,transactionType:'TRANSFER',amountSigned:-Math.round(Number(body.amount)*100),currency:'USD',depositorName:'Sender',recordedAt:result.completedAt});
    }else return reply(404,{});
    results.set(body.requestRef,result);if(path==='transfers'&&failure==='lost'&&attempts===1)return reply(503,{code:'FX_UNAVAILABLE'});
    return reply(path==='accounts'?201:200,result);
  });
  await page.goto('/tests/browser/banking-harness.html?global');return{writes,calls,balances:()=>({krw,usd})};
}
async function openUsd(page){await page.locator('.global-usd-entry').click();await expect(page.getByRole('heading',{name:'Your dollars, connected',exact:true})).toBeVisible();}
async function toConfirm(page,amount='12.34'){
  await page.getByRole('button',{name:'Send USD',exact:true}).click();await page.getByLabel('Recipient USD account number',{exact:true}).fill(RECIPIENT);await page.getByLabel('Amount to send',{exact:true}).fill(amount);await page.getByRole('button',{name:'Continue',exact:true}).click();
}
for(const width of [320,390])test(`USD opening, buy, sell, cents transfer and history (${width}px)`,async({page})=>{
  await page.setViewportSize({width,height:844});const state=await setup(page);await openUsd(page);
  await page.getByRole('button',{name:'Open USD account',exact:true}).click();await expect(page.getByRole('button',{name:'Open account',exact:true})).toBeDisabled();
  await page.getByLabel('I have reviewed the account terms and agree to open a USD account.',{exact:true}).check();await page.getByRole('button',{name:'Open account',exact:true}).click();
  await expect(page.getByRole('heading',{name:'Your USD account is open',exact:true})).toBeVisible();await page.getByRole('button',{name:'View account number',exact:true}).click();await expect(page.locator('.global-usd-number')).toHaveText('1002-999-988888');
  await page.getByRole('button',{name:'Done',exact:true}).click();await expect(page.locator('.global-usd-account h2')).toHaveText('0.00 USD');await expect.poll(()=>page.locator('.global-usd-account img').evaluate(image=>image.naturalWidth)).toBeGreaterThan(0);await page.screenshot({path:`/tmp/wonday-usd-account-${width}.png`});
  await page.getByRole('button',{name:'Exchange',exact:true}).click();await page.getByLabel('Amount to send',{exact:true}).fill('13000');await page.getByRole('button',{name:'Review exchange rate',exact:true}).click();
  await expect(page.locator('.global-usd-conversion')).toContainText('13,000 KRW');await expect(page.locator('.global-usd-conversion')).toContainText('10.00 USD');await page.screenshot({path:`/tmp/wonday-usd-quote-${width}.png`});
  await page.getByRole('button',{name:'Confirm exchange',exact:true}).click();await expect(page.getByRole('heading',{name:'Exchange completed',exact:true})).toBeVisible();await page.getByRole('button',{name:'Done',exact:true}).click();await expect(page.locator('.global-usd-account h2')).toHaveText('10.00 USD');
  await page.getByRole('button',{name:'Exchange',exact:true}).click();await page.getByRole('button',{name:'USD → KRW',exact:true}).click();await page.getByLabel('Amount to send',{exact:true}).fill('1.01');await page.getByRole('button',{name:'Review exchange rate',exact:true}).click();
  await expect(page.locator('.global-usd-conversion')).toContainText('1.01 USD');await expect(page.locator('.global-usd-conversion')).toContainText('1,313 KRW');await page.getByRole('button',{name:'Confirm exchange',exact:true}).click();await page.getByRole('button',{name:'Done',exact:true}).click();
  await toConfirm(page,'1.23');await expect(page.getByRole('heading',{name:'Send your USD?',exact:true})).toBeVisible();await page.screenshot({path:`/tmp/wonday-usd-transfer-${width}.png`});await page.getByRole('button',{name:'Send USD',exact:true}).click();await expect(page.getByRole('heading',{name:'USD transfer completed',exact:true})).toBeVisible();await page.getByRole('button',{name:'Done',exact:true}).click();
  await expect(page.locator('.global-usd-account h2')).toHaveText('7.76 USD');await expect(page.locator('.global-usd-history')).toContainText('−1.23 USD');await expect(page.locator('.global-usd-history')).toContainText('+10.00 USD');
  expect(state.balances()).toEqual({krw:118313,usd:776});expect(state.writes.map(w=>w.path)).toEqual(['accounts','exchanges','exchanges','transfers']);
  await page.getByRole('button',{name:'Back to home',exact:true}).click();await page.locator('.global-transfer-banner').click();await page.getByLabel('Recipient account number',{exact:true}).fill(RECIPIENT);await page.getByRole('button',{name:'Continue',exact:true}).click();await expect(page.locator('.bank-transfer-balance')).toContainText('118,313');
});
test('lost USD response is recovered by GET without a second debit',async({page})=>{
  const state=await setup(page,{opened:true,failure:'lost'});await openUsd(page);await toConfirm(page);await page.getByRole('button',{name:'Send USD',exact:true}).click();await expect(page.getByRole('heading',{name:'USD transfer completed',exact:true})).toBeVisible();expect(state.writes).toHaveLength(1);expect(state.balances().usd).toBe(8766);expect(state.calls.some(c=>c.startsWith('GET operations/'))).toBe(true);
});
test('pending USD request survives reload and retries only the original key after GET',async({page})=>{
  const state=await setup(page,{opened:true,failure:'pending'});await openUsd(page);await toConfirm(page);await page.getByRole('button',{name:'Send USD',exact:true}).click();await expect(page.getByRole('heading',{name:'Check your previous transaction',exact:true})).toBeVisible();expect(state.writes).toHaveLength(1);
  await page.reload();await page.locator('.global-usd-entry').click();await expect(page.getByRole('button',{name:'Retry original request',exact:true})).toBeVisible();expect(state.writes).toHaveLength(1);await page.getByRole('button',{name:'Retry original request',exact:true}).click();await expect(page.getByRole('heading',{name:'USD transfer completed',exact:true})).toBeVisible();expect(state.writes).toHaveLength(2);expect(state.writes[1].body).toEqual(state.writes[0].body);expect(state.balances().usd).toBe(8766);
});
test('expired quote and invalid precision or balance do not create a transaction',async({page})=>{
  const state=await setup(page,{opened:true,quoteLifetime:800});await openUsd(page);await page.getByRole('button',{name:'Exchange',exact:true}).click();await page.getByLabel('Amount to send',{exact:true}).fill('13000');await page.getByRole('button',{name:'Review exchange rate',exact:true}).click();await expect(page.getByRole('button',{name:'Request new quote',exact:true})).toBeVisible();expect(state.writes).toHaveLength(0);
  await page.getByRole('button',{name:'Cancel',exact:true}).click();await page.getByRole('button',{name:'Send USD',exact:true}).click();await page.getByLabel('Recipient USD account number',{exact:true}).fill(RECIPIENT);
  for(const amount of ['0','1.001','101.00','1e2']){await page.getByLabel('Amount to send',{exact:true}).fill(amount);await expect(page.getByRole('button',{name:'Continue',exact:true})).toBeDisabled();}expect(state.writes).toHaveLength(0);
});
test('domestic member sees an eligibility explanation and cannot open USD',async({page})=>{
  const state=await setup(page,{nationality:'DOMESTIC'});await expect(page.locator('.global-usd-entry')).toHaveCount(0);await page.locator('.global-home-tiles button').filter({hasText:'USD Transfer'}).click();await expect(page.getByRole('heading',{name:'For foreign national members',exact:true})).toBeVisible();expect(state.writes).toHaveLength(0);
});
test('USD inbox amounts use dollars and open the USD account instead of a KRW transaction',async({page})=>{
  await setup(page,{opened:true});
  const row={notificationRef:randomUUID(),accountRef:USD_REF,transactionRef:randomUUID(),transactionType:'TRANSFER',amountSigned:1234,currency:'USD',recordedAt:new Date().toISOString(),createdAt:new Date().toISOString(),readAt:null};
  await page.route('**/api/wonbank/notifications?*',r=>r.fulfill({json:{notifications:[row],nextCursor:null,hasNext:false}}));
  await page.route('**/api/wonbank/notifications/*/read',r=>r.fulfill({json:{notificationRef:row.notificationRef,readAt:new Date().toISOString()}}));
  await page.locator('.global-home-greeting-actions').getByRole('button',{name:/Notifications/}).click();
  await expect(page.locator('.bank-notification-list')).toContainText('12.34 USD');
  await expect(page.locator('.bank-notification-list')).not.toContainText('1,234 KRW');
  await page.locator('.bank-notification-list > button').click();await expect(page.locator('.global-usd')).toBeVisible();
  await expect(page.locator('.transaction-history')).toHaveCount(0);
  await page.getByRole('button',{name:'Close USD banking',exact:true}).click();await expect(page.locator('.bank-notification-center')).toBeVisible();
  await page.getByRole('button',{name:'Close notifications',exact:true}).click();await expect(page.locator('.global-home')).toBeVisible();
});
