import {test,expect} from '@playwright/test';
import {EMPLOYER} from '../farm-login-support.mjs';
import {OPTIONS} from '../farm-job-create-support.mjs';
import {options} from '../farm-job-server-search-support.mjs';
import {empPosting,mineBody} from '../farm-employer-support.mjs';

// Keep a dialog handler installed until acceptance finishes. A waitForEvent-only
// listener can disappear before Chrome finishes delivering the native alert.
async function expectStartedNotice(page, button) {
 let handler;
 const accepted = new Promise((resolve, reject) => {
  handler = async dialog => {
   try {
    expect(dialog.type()).toBe('alert');
    expect(dialog.message()).toContain('이미 시작');
    await dialog.accept();
    resolve();
   } catch (error) {
    await dialog.dismiss().catch(() => {});
    reject(error);
   }
  };
 });
 page.on('dialog', handler);
 try { await Promise.all([accepted, button.click()]); }
 finally { page.off('dialog', handler); }
}

async function enterFarm(page,mine=mineBody([empPosting(1)])){
 await page.setViewportSize({width:1400,height:1000});
 await page.route('https://fonts.googleapis.com/**',r=>r.abort());
 await page.route('https://fonts.gstatic.com/**',r=>r.abort());
 await page.route(/^http:\/\/127\.0\.0\.1:5178\/api\//,r=>{const path=new URL(r.request().url()).pathname;return r.fulfill({json:path.endsWith('/auth/me')?EMPLOYER:path.endsWith('/job-postings/options')?OPTIONS:path.endsWith('/job-search/options')?options():path.endsWith('/job-postings/mine')?mine:{unreadCount:0,totalCount:0}})});
 await page.goto('/');await page.locator('.studio-links').getByRole('button', { name: '도농인력중개플랫폼' }).click();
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

for(const blocked of ['confirmed','started','started-confirmed'])test('수정 불가 사유는 터치·키보드 조작 전에도 표시: '+blocked,async({page})=>{
 const posting=empPosting(1,{provinceCode:'41',districtCode:'41500',...(blocked!=='started'?{schedules:[{workScheduleId:11,workDate:'2026-12-20',plannedStartAt:'2026-12-20T08:00:00',plannedEndAt:'2026-12-20T17:00:00',breakStartAt:null,breakEndAt:null,status:'OPEN',termsVersion:1,applicantCount:1,pendingCount:0,confirmedCount:1,remainingSlots:2,recruiting:true}]}:{})});
 const mine=mineBody([posting],{},blocked.startsWith('started')?'2026-12-19T23:00:00Z':'2026-12-10T00:00:00Z');
 await enterFarm(page,mine);await page.setViewportSize({width:390,height:844});await page.getByRole('button',{name:/\[가상\] 고용주 공고 1/}).first().click();
 for(const panel of ['.farm-schedule-update','.farm-work-group-update']){if(blocked.startsWith('started')&&panel.includes('schedule')){const button=page.locator(panel).first().getByRole('button',{name:'날짜·시간 수정',exact:true});await expect(button).toBeEnabled();await expect(page.locator(panel+' .farm-edit-blocked-reason')).toHaveCount(0);await expectStartedNotice(page, button);continue;}if(blocked.startsWith('started')&&panel.includes('work-group')){await expect(page.locator(panel).getByRole('button',{name:'작업군 수정',exact:true})).toHaveCount(0);await expect(page.locator(panel+' .farm-edit-blocked-reason')).toHaveCount(0);continue;}const reason=page.locator(panel+' .farm-edit-blocked-reason').first();await expect(reason).toBeVisible();await page.keyboard.press('Tab');await expect(reason).toBeVisible();await expect(reason).toContainText(blocked==='confirmed'?'확정 근무':'이미 시작');await expect(page.locator(panel).first().getByRole('button',{name:panel.includes('schedule')?'날짜·시간 수정':'작업군 수정',exact:true})).toBeDisabled();}
 if(blocked==='started-confirmed'){
 const button=page.getByRole('button',{name:'이 날짜 모집 취소',exact:true}).first();await expect(button).toBeEnabled();await expectStartedNotice(page, button);
 }
});

test('날짜별 지원자: 전체 우선·네 탭·좌우 여백·상단 명단 새로고침',async({page})=>{
 const {page:applicantPage,item}=await import('../farm-applicants-support.mjs');
 await enterFarm(page);let reads=0;
 await page.route(/\/api\/farm\/job-postings\/1\/schedules\/11\/applications\?/,r=>{reads++;return r.fulfill({json:applicantPage([item(1)],{headcount:3,confirmedCount:1,remainingSlots:2})})});
 await page.setViewportSize({width:390,height:844});await page.getByRole('button',{name:/\[가상\] 고용주 공고 1/}).first().click();await page.getByRole('button',{name:'이 날짜 지원자 조회',exact:true}).first().click();
 const panel=page.locator('.farm-server-applicants');await expect(panel.locator('.farm-applicant-filters button')).toHaveText(['전체','지원 대기','미선정','선정']);await expect(panel.getByRole('button',{name:'전체',exact:true})).toHaveAttribute('aria-pressed','true');
 await expect(panel.locator('.farm-date-applicant-counts dd')).toHaveText(['3명','1명','2명']);await expect(panel.getByRole('button',{name:'처음부터 새로 조회',exact:true})).toHaveCount(0);await expect(panel.locator('.farm-date-applicant-back')).toHaveText('‹');
 const bounds=await panel.evaluate(el=>{const p=el.closest('.phone').getBoundingClientRect(),r=el.getBoundingClientRect();return{left:r.left-p.left,right:p.right-r.right}});expect(bounds.left).toBeGreaterThanOrEqual(18);expect(bounds.right).toBeGreaterThanOrEqual(18);
 const n=reads;await panel.getByRole('button',{name:'내 공고 새로고침',exact:true}).click();await expect.poll(()=>reads).toBe(n+1);
 await page.screenshot({path:'test-results/date-applicant-layout.png'});
});
