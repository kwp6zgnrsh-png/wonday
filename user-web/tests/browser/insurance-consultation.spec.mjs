import {test,expect} from '@playwright/test';
import {RESPONSE,POLICY_RESPONSE} from '../insurance-consultation-fixtures.mjs';

for(const width of [320,390])test(`보험 홈 고정 상담 버튼·전체 대화·근거·원래 홈 복귀 (${width}px)`,async({page})=>{
 test.setTimeout(90_000);
 await page.emulateMedia({reducedMotion:'reduce'});
 await page.setViewportSize({width,height:844});
 const bodies=[],errors=[];page.on('pageerror',error=>errors.push(error.message));
 await page.route('https://fonts.googleapis.com/**',r=>r.abort());await page.route('https://fonts.gstatic.com/**',r=>r.abort());
 await page.route('https://api.open-meteo.com/**',r=>r.fulfill({json:{daily:{weather_code:[0],temperature_2m_max:[12],precipitation_probability_max:[0],wind_gusts_10m_max:[10]},current:{temperature_2m:8}}}));
 await page.route('**/api/**',async route=>{
  const pathname=new URL(route.request().url()).pathname;
  if(!pathname.startsWith('/api/')){await route.continue();return;}
  if(pathname==='/api/insurance/consultation/messages'){
   bodies.push(route.request().postDataJSON());expect(route.request().headers()['x-csrf-token']).toBe('consultation-browser-fixture');
   await route.fulfill({json:bodies.length>=3?POLICY_RESPONSE:RESPONSE});return;
  }
  const value=pathname==='/api/insurance/auth/me'?{id:701,name:'가상 상담 고객',role:'WORKER',nationalityType:'DOMESTIC'}:
    pathname==='/api/insurance/auth/csrf'?{headerName:'X-CSRF-TOKEN',token:'consultation-browser-fixture'}:
    pathname==='/api/insurance/consultation/status'?{enabled:true,available:true}:[];
  await route.fulfill({status:['/api/farm/auth/me','/api/wonbank/auth/me'].includes(pathname)?401:200,json:value});
 });
 await page.goto('/',{waitUntil:'domcontentloaded'});await page.locator('.home-apps button').filter({hasText:'WONDAY 보험'}).click();
 await page.evaluate(()=>document.fonts.ready);
 const fab=page.getByRole('button',{name:'AI 상담 열기',exact:true}),screen=page.locator('.phone > .screen');
 await expect(fab).toBeVisible();await expect(page.locator('.bottom-nav button')).toHaveCount(5);
 const positions=[];
 for(const fraction of [0,1,0.5,1]){
  await screen.evaluate((el,f)=>{el.scrollTop=(el.scrollHeight-el.clientHeight)*f;},fraction);
  positions.push(await fab.evaluate(el=>{const r=el.getBoundingClientRect(),p=el.closest('.phone').getBoundingClientRect(),nav=el.closest('.phone').querySelector('.bottom-nav').getBoundingClientRect();return {right:p.right-r.right,bottom:p.bottom-r.bottom,navClear:r.bottom<nav.top};}));
 }
 for(const pos of positions){expect(pos.right).toBeCloseTo(positions[0].right,0);expect(pos.bottom).toBeCloseTo(positions[0].bottom,0);expect(pos.navClear).toBe(true);}
 const scroll=await screen.evaluate(el=>el.scrollTop);expect(scroll).toBeGreaterThan(0);
 await page.screenshot({animations:'disabled',path:test.info().outputPath('home-floating.png')});
 await fab.click();const dialog=page.getByRole('dialog',{name:'WON데이 AI 상담',exact:true});await expect(dialog).toBeVisible();
 await expect(dialog.getByText('AI 답변은 조회 내역에 대한 안내예요.',{exact:false})).toHaveCount(0);
 await page.screenshot({animations:'disabled',path:test.info().outputPath('consultation-welcome.png')});
 const inputStyle=await dialog.locator('#consultation-question').evaluate(el=>{const s=getComputedStyle(el);return {border:s.borderTopWidth,background:s.backgroundColor,resize:s.resize};});
 expect(inputStyle).toEqual({border:'0px',background:'rgba(0, 0, 0, 0)',resize:'none'});
 const composer=await dialog.locator('.consultation-composer').boundingBox();
 const logBox=await dialog.locator('.consultation-log').boundingBox();
 expect(logBox.height).toBeGreaterThan(composer.height*2);
 await expect(dialog.locator('#consultation-question')).toBeEnabled();expect(await screen.evaluate(el=>el.inert)).toBe(true);
 await expect(dialog.getByRole('button',{name:'상담 닫고 홈으로',exact:true})).toBeFocused();
 await page.keyboard.press('Shift+Tab');await expect(dialog.locator('#consultation-question')).toBeFocused();
 await dialog.locator('#consultation-question').fill('왜 아직 입금되지 않았어?');await dialog.getByRole('button',{name:'질문 보내기',exact:true}).click();
 await expect(dialog.locator('.consultation-turn')).toHaveCount(1);expect(bodies[0]).toEqual({message:'왜 아직 입금되지 않았어?',history:[]});
 await dialog.locator('.consultation-evidence summary').click();await expect(dialog.locator('.consultation-facts')).toHaveCount(2);
 await expect(dialog.locator('.consultation-evidence')).toContainText('지급 확인 중');await expect(dialog.locator('.consultation-evidence')).toContainText('50,000원');
 await dialog.locator('#consultation-question').fill('금액은 왜 이래?');await dialog.getByRole('button',{name:'질문 보내기',exact:true}).click();
 await expect(dialog.locator('.consultation-turn')).toHaveCount(2);expect(bodies[1].history).toEqual([{role:'USER',content:'왜 아직 입금되지 않았어?'},{role:'ASSISTANT',content:RESPONSE.answer}]);
 await page.screenshot({animations:'disabled',path:test.info().outputPath('consultation.png')});
 expect(await dialog.evaluate(el=>el.scrollWidth<=el.clientWidth)).toBe(true);
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
 await dialog.locator('#consultation-question').fill('101번 약관 근거도 보여줘');await dialog.getByRole('button',{name:'질문 보내기',exact:true}).click();
 await expect(dialog.locator('.consultation-turn')).toHaveCount(3);
 await dialog.locator('.consultation-turn').last().locator('.consultation-evidence > summary').click();
 await dialog.locator('.consultation-policy-clause > summary').click();
 await expect(dialog.locator('.consultation-policy blockquote')).toContainText('기상취소와 기상 기준');
 await expect(dialog.locator('.consultation-policy')).toContainText('가입 약관');
 await expect(dialog.locator('.consultation-policy')).toContainText('버전 1');
 await page.screenshot({animations:'disabled',path:test.info().outputPath('consultation-policy.png')});
 expect(await dialog.evaluate(el=>el.scrollWidth<=el.clientWidth)).toBe(true);
 await page.keyboard.press('Escape');await expect(dialog).toHaveCount(0);await expect(fab).toBeFocused();
 expect(await screen.evaluate(el=>el.scrollTop)).toBe(scroll);expect(await screen.evaluate(el=>el.inert)).toBe(false);
 await page.locator('.bottom-nav button').filter({hasText:'보험금 청구'}).click();await expect(fab).toHaveCount(0);
 await expect(page.getByRole('button',{name:'이 청구 상담하기',exact:true})).toHaveCount(0);
 expect(errors).toEqual([]);
});
