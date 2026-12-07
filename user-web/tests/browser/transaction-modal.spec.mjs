import {test,expect} from '@playwright/test';
import { mockBankingBackend, loginToBanking } from './banking-api-fixture.mjs';
test.beforeEach(async ({page}) => { await mockBankingBackend(page); });
async function history(page){await page.goto('/tests/browser/banking-harness.html');await loginToBanking(page);await page.locator('.bank-balance-history').click();await expect(page.locator('.transaction-history')).toBeVisible();}
test('filters and search contain keyboard focus and restore their opener',async({page})=>{
 await history(page);const trigger=page.locator('.transaction-toolbar>button').last();await trigger.click();
 const sheet=page.getByRole('dialog',{name:'조회조건 선택'});const close=sheet.getByRole('button',{name:'닫기',exact:true});await expect(close).toBeFocused();
 await page.keyboard.press('Shift+Tab');await expect(sheet.getByRole('button',{name:'적용하기'})).toBeFocused();await page.keyboard.press('Tab');await expect(close).toBeFocused();
 await page.keyboard.press('Escape');await expect(sheet).toBeHidden();await expect(trigger).toBeFocused();
 await trigger.click();await sheet.getByRole('button',{name:'적용하기'}).click();await expect(trigger).toBeFocused();
 const search=page.getByRole('button',{name:'거래 내역 검색',exact:true});await search.click();const modal=page.getByRole('dialog',{name:'거래내역 검색'});
 await expect(modal.getByRole('textbox')).toBeFocused();await page.keyboard.press('Tab');await expect(modal.getByRole('button',{name:'검색 닫기'})).toBeFocused();await page.keyboard.press('Shift+Tab');await expect(modal.getByRole('textbox')).toBeFocused();await page.keyboard.press('Escape');await expect(search).toBeFocused();
});
test('search text stays in memory and disappears on reentry',async({page})=>{
 await history(page);await page.getByRole('button',{name:'거래 내역 검색',exact:true}).click();await page.getByRole('textbox').fill('개인 검색 이름');await page.getByRole('textbox').press('Enter');
 expect(await page.evaluate(()=>localStorage.getItem('wonday:transaction-searches'))).toBeNull();await page.getByRole('button',{name:'거래 내역 검색',exact:true}).click();await expect(page.locator('.transaction-recent')).toContainText('개인 검색 이름');await page.keyboard.press('Escape');await page.getByRole('button',{name:'뒤로',exact:true}).click();await page.locator('.bank-balance-history').click();await page.getByRole('button',{name:'거래 내역 검색',exact:true}).click();await expect(page.locator('.transaction-recent')).toBeEmpty();
});
