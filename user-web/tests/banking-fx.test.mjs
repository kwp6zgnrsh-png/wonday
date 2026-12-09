import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, viteServer, json, installFetch } from './farm-login-support.mjs';
import { installBankingFetch, BANK_ACCOUNT, BANK_CUSTOMER } from './banking-api-support.mjs';
installDom();
const vite = await viteServer(); after(() => vite.close());
const model = await vite.ssrLoadModule('/src/domains/banking/fxModel.ts');
const api = await vite.ssrLoadModule('/src/domains/banking/api/fxApi.ts');
const requestRef = '51000000-0000-4000-8000-000000000001';
const quoteRef = '52000000-0000-4000-8000-000000000001';
const usdRef = '53000000-0000-4000-8000-000000000001';
const pending = { kind: 'TRANSFER', request: { requestRef, sourceAccountRef: usdRef, destinationAccountNumber: '1002123456789', amount: '12.34' } };
const result = { requestRef, transactionRef: '54000000-0000-4000-8000-000000000001', kind: 'USD_TRANSFER', sourceAccountRef: usdRef, destinationLastFour: '6789', sourceCurrency: 'USD', destinationCurrency: 'USD', debitAmount: '12.34', creditAmount: '12.34', quoteRef: null, completedAt: '2026-12-09T00:00:00Z' };
const signal = () => new AbortController().signal;
test('USD 금액을 부동소수점 곱셈 없이 센트로 변환하고 범위·소수점 제한을 지킨다', () => {
  assert.equal(model.fxMinor('0.01','USD'), 1);
  assert.equal(model.fxMinor('12.34','USD'),1234);
  assert.equal(model.fxMinor('90071992547409.91','USD'),Number.MAX_SAFE_INTEGER);
  for (const value of ['0','-1','1e2','0.001','NaN','90071992547409.92','1.']) assert.equal(model.fxMinor(value,'USD'),null);
  assert.equal(model.fxMinor('1.00','KRW'),null);
  assert.equal(model.formatMinorMoney(1234,'USD',true),'12.34 USD');
  assert.equal(model.formatMinorMoney(1000,'KRW',false),'1,000원');
  assert.equal(model.formatMinorMoney(Number.MAX_SAFE_INTEGER,'USD',true),'90,071,992,547,409.91 USD');
});
test('미확정 FX 요청은 회원별로 보관하고 다른 요청 덮어쓰기와 잘못된 본문을 차단한다', () => {
  sessionStorage.clear();
  model.saveFxPending(BANK_CUSTOMER.customerRef,pending);
  assert.deepEqual(model.readFxPending(BANK_CUSTOMER.customerRef),pending);
  assert.equal(model.readFxPending('another-customer'),null);
  assert.throws(() => model.saveFxPending(BANK_CUSTOMER.customerRef,{ ...pending,request: { ...pending.request, amount: '12.35' }}));
  assert.equal(model.validFxPending({ kind: 'OPEN',request:{requestRef,password:'secret'}}),false);
  model.clearFxPending(BANK_CUSTOMER.customerRef,'wrong-reference');
  assert.deepEqual(model.readFxPending(BANK_CUSTOMER.customerRef),pending);
  model.clearFxPending(BANK_CUSTOMER.customerRef,requestRef);
  assert.equal(model.readFxPending(BANK_CUSTOMER.customerRef),null);
});
test('USD 이체는 CSRF·기존 요청 키·문자열 금액만 보내고 불일치 응답은 성공으로 처리하지 않는다', async () => {
  const mock = installBankingFetch();
  mock.api.on('POST','/api/wonbank/fx/transfers',json(200,result));
  assert.deepEqual(await api.postFxOperation(pending,signal()),result);
  const write = mock.api.calls.find(c=>c.method==='POST');
  assert.deepEqual(JSON.parse(write.init.body),pending.request);
  assert.equal(write.init.headers['X-CSRF-TOKEN'],'banking-csrf-test');
  for (const change of [{debitAmount:'12.35',creditAmount:'12.35'},{sourceAccountRef:BANK_ACCOUNT.accountRef},{destinationLastFour:'9999'},{sourceCurrency:'KRW'},{quoteRef}]) {
    mock.api.on('POST','/api/wonbank/fx/transfers',json(200,{...result,...change}));
    await assert.rejects(api.postFxOperation(pending,signal()));
  }
});
test('복구 조회는 GET만 보내며 환전 결과의 견적 참조값까지 대조한다', async () => {
  const mock = installFetch();
  const p = {kind:'EXCHANGE',request:{requestRef,quoteRef}};
  const r = {...result,kind:'EXCHANGE',sourceCurrency:'KRW',debitAmount:'16049',creditAmount:'12.34',quoteRef};
  const path = `/api/wonbank/fx/operations/${requestRef}?kind=EXCHANGE`;
  mock.on('GET',path,json(200,r));
  assert.deepEqual(await api.lookupFxOperation(p,signal()),r);
  assert.deepEqual(mock.calls.map(c=>c.method),['GET']);
  mock.on('GET',path,json(200,{...r,quoteRef:requestRef}));
  await assert.rejects(api.lookupFxOperation(p,signal()));
});
test('견적의 출금액·통화·입금액·출처 형식과 실패 코드를 검사한다', async () => {
  const mock=installBankingFetch();
  const quote={ quoteRef, sourceAccountRef:BANK_ACCOUNT.accountRef,destinationAccountRef:usdRef,sourceCurrency:'KRW',destinationCurrency:'USD',debitAmount:'13000',creditAmount:'10.00',krwPerUsd:'1300.00000000',rateDate:'2026-12-09',expiresAt:'2026-12-09T00:02:00Z',fee:'0' };
  mock.api.on('POST','/api/wonbank/fx/quotes',json(200,quote));
  assert.deepEqual(await api.createFxQuote(BANK_ACCOUNT.accountRef,usdRef,'13000',signal()),quote);
  for (const change of [{creditAmount:'0'},{debitAmount:'12000'},{destinationCurrency:'KRW'},{fee:'100'},{krwPerUsd:'0'}]) {
    mock.api.on('POST','/api/wonbank/fx/quotes',json(200,{...quote,...change}));
    await assert.rejects(api.createFxQuote(BANK_ACCOUNT.accountRef,usdRef,'13000',signal()));
  }
  mock.api.on('POST','/api/wonbank/fx/quotes',json(409,{code:'FX_INSUFFICIENT_BALANCE',message:'잔액이 부족합니다.'}));
  await assert.rejects(api.createFxQuote(BANK_ACCOUNT.accountRef,usdRef,'13000',signal()),e=>e.code==='FX_INSUFFICIENT_BALANCE'&&e.status===409);
});

test('USD 알림을 센트 원문 대신 달러로 표시하고 알림 API도 USD를 허용한다', async () => {
  const React = await import('react'); const { renderToStaticMarkup } = await import('react-dom/server');
  const { BankTransactionBanner } = await vite.ssrLoadModule('/src/domains/banking/BankTransactionNotification.tsx');
  const bankApi = await vite.ssrLoadModule('/src/domains/banking/api/bankingApi.ts');
  const row = {notificationRef:requestRef,accountRef:usdRef,transactionRef:quoteRef,transactionType:'TRANSFER',amountSigned:1234,currency:'USD',recordedAt:'2026-12-09T00:00:00Z',createdAt:'2026-12-09T00:00:00Z',readAt:null};
  const mock=installFetch();mock.on('GET','/api/wonbank/notifications?size=100',json(200,{notifications:[row],nextCursor:null,hasNext:false}));
  assert.equal((await bankApi.getBankNotifications(null,signal())).notifications[0].amountSigned,1234);
  const markup=renderToStaticMarkup(React.createElement(BankTransactionBanner,{banner:{notification:row,maskedAccountNumber:'****-***-**1234',depositorName:'Sender'},closing:false}));
  assert.match(markup,/12\.34 USD/);assert.doesNotMatch(markup,/1,234원/);
});
