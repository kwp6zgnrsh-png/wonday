import {test,expect} from '@playwright/test';
import {EMPLOYER} from '../farm-login-support.mjs';
import {OPTIONS} from '../farm-job-create-support.mjs';
import {options} from '../farm-job-server-search-support.mjs';
import {empPosting,mineBody} from '../farm-employer-support.mjs';

async function enterFarm(page){
 await page.setViewportSize({width:1400,height:1000});
 await page.route('https://fonts.googleapis.com/**',r=>r.abort());
 await page.route('https://fonts.gstatic.com/**',r=>r.abort());
 await page.route(/^http:\/\/127\.0\.0\.1:5178\/api\//,r=>{const path=new URL(r.request().url()).pathname;return r.fulfill({json:path.endsWith('/auth/me')?EMPLOYER:path.endsWith('/job-postings/options')?OPTIONS:path.endsWith('/job-search/options')?options():path.endsWith('/job-postings/mine')?mineBody([empPosting(1)]):{unreadCount:0,totalCount:0}})});
 await page.goto('/');await page.locator('.studio-links button').nth(1).click();
}
for(const width of [390,320])test(`고용주 등록: 주소 통합·30분 시간·선택창 경계 (${width}px)`,async({page})=>{
 await enterFarm(page);await page.locator('.bottom-nav button').nth(1).click();
 await page.setViewportSize({width,height:844});
 await expect(page.locator('select[name=city]')).toHaveCount(0);
 await page.locator('select[name=districtCode]').selectOption('41500');
 await page.locator('input[name=place]').fill('장호원읍 샘터길 12');
 await expect(page.locator('input[name=workLocation]')).toHaveValue('경기도 이천시 장호원읍 샘터길 12');
 await expect(page.locator('select[name=districtCode]')).toHaveValue('41500');
 const crop=page.locator('select[name=cropCode]');await crop.scrollIntoViewIfNeeded();await crop.click();
 const bounds=await crop.evaluate(el=>({field:el.getBoundingClientRect().width,picker:parseFloat(getComputedStyle(el,'::picker(select)').width),right:el.getBoundingClientRect().right,phone:el.closest('.phone').getBoundingClientRect().right}));
 expect(Math.abs(bounds.field-bounds.picker)).toBeLessThan(2);expect(bounds.right).toBeLessThanOrEqual(bounds.phone);await page.keyboard.press('Escape');
 for(const name of ['start','end','rs','re'])await expect(page.locator(`input[name=${name}]`)).toHaveValue('');
 const summary=page.getByLabel('근무 시작 선택',{exact:true});await expect(summary).toContainText('-- : --');await summary.click();
 const picker=summary.locator('..');const times=await picker.locator('button').allTextContents();expect(times.filter(t=>/^\d{2}:(00|30)$/.test(t))).toHaveLength(48);
 await picker.getByRole('button',{name:'08:30',exact:true}).click();await expect(page.locator('input[name=start]')).toHaveValue('08:30');
});
test('고용주 홈은 통계 두 칸, MY는 전체 통계 네 칸',async({page})=>{
 await enterFarm(page);await page.setViewportSize({width:390,height:844});
 await expect(page.locator('.farm-home-employer-stats button')).toHaveCount(2);
 await expect(page.locator('.farm-employer-query')).not.toContainText('조회 기준:');
 await page.locator('.bottom-nav button').last().click();
 await expect(page.locator('.farm-employer-profile-metrics button')).toHaveCount(4);
 await expect(page.locator('.farm-employer-profile-metrics button > span')).toHaveText(['등록 공고','모집 중','지원자','지원 대기']);
});
