import { test, expect } from '@playwright/test';
import { EMPLOYER, CSRF } from '../farm-login-support.mjs';
import { empPosting, empSchedule, mineBody } from '../farm-employer-support.mjs';
import { item, page as applicantPage } from '../farm-applicants-support.mjs';
import { selectedDetail, completedDetail, receiptBody, COMPLETED_AT } from '../farm-work-completion-support.mjs';

for (const width of [320, 390]) test(`근무 완료 확인 → 지급 결과 조회 (${width}px)`, async ({ page }) => {
  let completed = false; let paid = false; let posts = 0; let salaryReads = 0;
  const posting = empPosting(1, { title: '급여 연결 확인 공고', schedules: [empSchedule(11, '2026-12-20', { applicantCount: 2, pendingCount: 1, confirmedCount: 1 })] });
  await page.route('http://127.0.0.1:5178/api/**', route => {
    const path = new URL(route.request().url()).pathname;
    const send = value => route.fulfill({ json: value });
    if (path === '/api/farm/auth/me') return send(EMPLOYER);
    if (path.endsWith('/auth/me')) return route.fulfill({ status: 401, json: {} });
    if (path === '/api/farm/auth/csrf') return send(CSRF);
    if (path === '/api/farm/job-postings/mine') return send(mineBody([posting]));
    if (path === '/api/farm/job-postings/1/schedules/11/applications') return send(applicantPage([item(1), item(2)]));
    if (path === '/api/farm/job-postings/1/schedules/11/applications/101') return send(completed ? completedDetail() : selectedDetail());
    if (path === '/api/farm/work-assignments/7001/completion') {
      posts++; completed = true;
      expect(route.request().method()).toBe('POST'); expect(route.request().postData()).toBe(null);
      expect(route.request().headers()[CSRF.headerName.toLowerCase()]).toBe(CSRF.token);
      return send(receiptBody());
    }
    if (path === '/api/farm/work-assignments/7001/salary-payment') {
      salaryReads++; expect(route.request().method()).toBe('GET');
      return send({ paymentId: 1, workAssignmentId: 7001, amount: 150000, currency: 'KRW', status: paid ? 'PAID' : 'CONFIRMING',
        workCompletedAt: COMPLETED_AT, requestedAt: '2026-12-20T08:00:01Z', paidAt: paid ? '2026-12-20T08:00:02Z' : null });
    }
    if (path.endsWith('/summary')) return send({ totalCount: 0, unreadCount: 0 });
    return send({ items: [], nextCursor: null, hasNext: false });
  });
  await page.setViewportSize({ width: 1400, height: 1000 });
  await page.goto('/'); await page.locator('.studio-links').getByRole('button', { name: '도농인력중개플랫폼' }).click();
  await page.locator('.bottom-nav').getByRole('button', { name: '내 공고', exact: true }).click();
  await page.locator('.farm-management-farms button').first().click();
  await page.locator('.farm-job-card').filter({ hasText: '급여 연결 확인 공고' }).click();
  await page.getByRole('button', { name: '이 날짜 지원자 조회', exact: true }).click();
  await page.locator('.farm-management-applicant').filter({ hasText: '가상 지원자 1' }).click();
  expect(salaryReads).toBe(0);
  await page.getByRole('button', { name: '근무 완료 처리', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: '근무 완료 확인' });
  await expect(dialog).toContainText('급여 지급을 시작해요'); expect(posts).toBe(0);
  await dialog.getByRole('button', { name: '근무 완료 확정', exact: true }).click();
  const salary = page.getByRole('region', { name: '급여 지급 내역' });
  await expect(salary).toContainText('지급 결과 확인 중'); await expect(salary).toContainText('150,000원'); expect(posts).toBe(1);
  paid = true; await salary.getByRole('button', { name: '새로고침', exact: true }).click();
  await expect(salary.locator('.farm-payment-status')).toHaveText('지급 완료'); expect(posts).toBe(1);
  await page.setViewportSize({ width, height: 844 }); await salary.scrollIntoViewIfNeeded();
  expect(await salary.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true);
  await page.screenshot({ path: `/tmp/wonday-farm-salary-payment-${width}.png` });
});
