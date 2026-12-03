import { test, expect } from '@playwright/test';

test('MY 메뉴의 긴 화면 상단·짧은 카드 하단·초기화가 동작한다', async ({ page }) => {
  await page.setViewportSize({width:1280,height:1000});
  await page.route('**/api/**',async route=>{
    const url=new URL(route.request().url()).pathname;
    if(!url.startsWith('/api/')){await route.continue();return;}
    const json=url==='/api/insurance/auth/me'?{id:701,name:'김하루',role:'WORKER',nationalityType:'DOMESTIC'}:url==='/api/insurance/platform/link'?{linked:false,consentRequired:true,requiredConsentVersion:'farm-platform-v1',consentVersion:null,consentedAt:null}:url==='/api/insurance/auth/csrf'?{headerName:'X-CSRF-TOKEN',token:'test-token'}:url==='/api/insurance/member/account'?route.request().method()==='PUT'?{registered:true,bankCode:'020',maskedAccountNumber:'1002-***-123456',accountHolderName:'김하루'}:{registered:false,bankCode:null,maskedAccountNumber:null,accountHolderName:null}:[];
    await route.fulfill({status:url==='/api/farm/auth/me'?401:200,contentType:'application/json',body:JSON.stringify(json)});
  });
  await page.route('https://api.open-meteo.com/**',route=>route.fulfill({json:{daily:{weather_code:[61],temperature_2m_max:[12],precipitation_probability_max:[80],wind_gusts_10m_max:[10]},current:{temperature_2m:8}}}));
  await page.goto('/');
  await page.locator('.studio-links button').filter({hasText:'WON데이 보험'}).click();
  await page.locator('.bottom-nav button').filter({hasText:'MY'}).click();
  const menu=page.getByRole('group',{name:'MY 서비스'});
  await expect(menu.getByRole('button')).toHaveCount(4);
  await menu.getByRole('button',{name:/플랫폼 연동/}).click();
  await expect(page.locator('#my-platform-panel')).toBeVisible();
  await expect.poll(()=>page.locator('#my-platform-panel').evaluate(el=>Math.round(el.getBoundingClientRect().top-el.closest('.screen').getBoundingClientRect().top))).toBe(14);
  await page.locator('.bottom-nav button').filter({hasText:'MY'}).click();
  await expect(page.locator('#my-platform-panel')).toBeHidden();
  await expect.poll(()=>page.locator('.screen').evaluate(el=>el.scrollTop)).toBe(0);
  await menu.getByRole('button',{name:/급여계좌 연동/}).click();
  await expect(page.locator('#my-salary-panel')).toBeVisible();
  await expect(page.locator('#my-salary-panel')).toBeInViewport({ratio:1});
  await page.getByRole('button',{name:'농업 연동 확인',exact:true}).click();
  await expect(menu.getByRole('button',{name:/플랫폼 연동/})).toBeFocused();
  if(process.env.VITE_INSURANCE_ACCOUNT_ENABLED==='true'){
    await menu.getByRole('button',{name:/MY 계좌/}).click();
    const account=page.locator('#my-account-panel');
    await expect(account.locator('select[name=bankCode]')).toBeVisible();
    await account.locator('select[name=bankCode]').selectOption('020');
    await account.locator('input[name=accountNumber]').fill('1002123123456');
    await account.locator('input[name=accountHolderName]').fill('김하루');
    await account.getByRole('button',{name:'1원 인증 요청',exact:true}).click();
    const code=account.locator('input[name=accountDemoCode]');
    await expect(code).toHaveCSS('background-color','rgb(255, 255, 255)');
    await code.fill('1234');await account.getByRole('button',{name:'인증 확인',exact:true}).click();
    await account.getByRole('button',{name:'계좌 저장',exact:true}).click();
    await expect(account).toContainText('계좌를 등록했어요.');
  }
});
