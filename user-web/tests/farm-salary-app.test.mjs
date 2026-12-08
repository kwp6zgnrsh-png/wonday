// 급여 계좌 메뉴는 독립 은행 연결 화면으로 이동한다. 기존 계좌번호 저장 폼은 노출하지 않는다.
import assert from 'node:assert/strict';
import { after, afterEach, beforeEach, test } from 'node:test';
import { CSRF, EMPLOYER, WORKER, byText, click, flush, installDom, installFetch, json, setInput, viteServer } from './farm-login-support.mjs';
import { MINE_URL, mineBody } from './farm-employer-support.mjs';
import { SALARY_URL, none } from './farm-salary-support.mjs';
import { noBankLink, noVerification, noBankAccount } from './farm-banking-support.mjs';
installDom();
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule('/src/app/App.tsx');
const { agriworkName } = await vite.ssrLoadModule('/src/domains/farm/model/agriworkBrand.ts');
let fx, root, container, member;
const settle = async () => { await act(async () => { await flush(20); }); };
const press = async element => { assert.ok(element, '누를 요소'); await act(async () => click(element)); await settle(); };
const $ = selector => container.querySelector(selector);
const nav = label => press(byText(container, '.bottom-nav button', label));
const openFarm = () => press(byText(container, '.studio-links button', agriworkName));
const card = () => $('.farm-banking-connection');
async function mount() { container = document.createElement('div'); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(App))); await settle(); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); member = WORKER; fx = installFetch();
  fx.always('GET', '/api/farm/auth/me', () => json(member ? 200 : 401, member ?? {}));
  fx.always('GET', '/api/farm/auth/csrf', () => json(200, CSRF));
  fx.always('GET', MINE_URL, () => json(200, mineBody([])));
  fx.always('GET', '/api/farm/me/banking/member-link', () => json(200, noBankLink()));
  fx.always('GET', '/api/farm/me/banking/one-won-verifications/current', () => json(200, noVerification()));
  fx.always('GET', '/api/farm/me/banking/salary-account', () => json(200, noBankAccount(member.role)));
});
afterEach(async () => { await act(async () => root.unmount()); container.remove(); });
for (const role of ['WORKER', 'EMPLOYER']) test(role + ': 계좌 메뉴를 누르면 MY를 대체하는 연결 화면이 열리고 뒤로 가면 메뉴로 돌아온다', async () => {
  member = role === 'WORKER' ? WORKER : EMPLOYER; await mount(); await openFarm(); await nav('MY');
  assert.equal(card(), null); assert.ok($('.farm-profile'));
  assert.equal(fx.calls.some(c => c.url.includes('/me/banking/')), false);
  await press(byText(container, '.farm-profile-menu-grid button', role === 'WORKER' ? '급여 수령 계좌' : '급여 출금 계좌'));
  assert.ok(card()); assert.equal($('.farm-profile'), null); assert.equal($('.farm-salary-section'), null);
  assert.equal(fx.calls.some(c => c.url === SALARY_URL), false);
  await press(byText(container, '.app-header button', '뒤로')); assert.equal(card(), null); assert.ok($('.farm-profile'));
  assert.equal(fx.calls.some(c => ['POST', 'PUT', 'DELETE'].includes(c.method)), false);
});

test("MY는 지원 내역을 중복 표시하지 않고 지원한 일자리 클릭 시 내 근무로 이동한다", async () => {
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  await mount(); await openFarm(); await nav("MY");
  assert.equal($(".farm-server-applications"), null);
  assert.equal(container.querySelectorAll(".farm-profile-editor-section").length, 2);
  await press(byText(container, ".farm-profile-metrics button", "지원한 일자리"));
  assert.equal($(".farm-profile"), null);
  assert.ok($(".farm-server-applications"));
  assert.equal(byText(container, ".bottom-nav button", "내 근무").getAttribute("aria-current"), "page");
});


test("이력서 저장 후 폼이 접히고 다시 수정하면 저장한 내용 유지", async () => {
  let record={registered:false,summary:"",experience:"",vehicleOwnership:null,version:0,updatedAt:null};
  fx.always("GET","/api/farm/me/resume",()=>json(200,record)).always("PUT","/api/farm/me/resume",call=>{const b=JSON.parse(call.init.body);record={registered:true,summary:b.summary,experience:b.experience,vehicleOwnership:b.vehicleOwnership,version:b.expectedVersion+1,updatedAt:"2026-12-04T00:00:00Z"};return json(200,record);});
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  await mount(); await openFarm(); await nav("MY");
  await press(byText(container, ".farm-profile-menu-grid button", "이력서·경력"));
  await act(async () => {
    setInput($('textarea[name="summary"]'), "저장한 자기소개");
    setInput($('textarea[name="experience"]'), "수확 경험");
    click($('input[name="vehicleOwnership"][value="OWNED"]'));

  });
  await settle();
  await press($('form[aria-label="이력서·경력"] input[type="checkbox"]'));
  await press($('form[aria-label="이력서·경력"] button[type="submit"]'));
  assert.equal($('form[aria-label="이력서·경력"]'), null);
  assert.equal(fx.calls.filter(c=>c.url==="/api/farm/me/resume"&&c.method==="PUT").length,1);
  await press(byText(container, ".farm-profile-editor-section button", "이력서 수정"));
  assert.equal($('textarea[name="summary"]').value, "저장한 자기소개");
  assert.equal($('textarea[name="experience"]').value, "수확 경험");
  assert.equal($('input[name="vehicleOwnership"][value="OWNED"]').checked, true);
});

test("MY와 홈 탭을 다시 누르면 선택한 하위 화면과 보기 방식을 초기화한다", async () => {
  fx.always("GET", "/api/farm/me/resume", () => json(200, { registered: false, summary: "", experience: "", vehicleOwnership: null, version: 0, updatedAt: null }));
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  await mount(); await openFarm(); await nav("MY");
  await press(byText(container, ".farm-profile-editor-section button", "이력서 수정"));
  await act(async () => setInput(container.querySelector('textarea[name="summary"]'), "저장하지 않은 내용"));
  assert.ok(container.querySelector('form[aria-label="이력서·경력"]'));
  await nav("MY");
  assert.equal(container.querySelector('form[aria-label="이력서·경력"]'), null);
  assert.equal(card(), null, "급여 계좌 메뉴를 열기 전 연결 화면 없음");
  assert.equal(card(), null);
  await nav("MY");
  assert.equal(card(), null);
  await nav("홈");
  await press(byText(container, ".farm-home-view-toggle button", "캘린더형"));
  assert.equal(byText(container, ".farm-home-view-toggle button", "캘린더형").getAttribute("aria-pressed"), "true");
  await nav("홈");
  assert.equal(byText(container, ".farm-home-view-toggle button", "목록형").getAttribute("aria-pressed"), "true");
});

test("MY 기본 화면의 계좌는 독립 화면 메뉴이며 이력서·맞춤 설정 편집은 유지한다", async () => {
  fx.always("GET", "/api/farm/me/resume", () => json(200, { registered: false, summary: "", experience: "", vehicleOwnership: null, version: 0, updatedAt: null }));
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  fx.always("GET", "/api/farm/me/job-preferences", () => json(200, { registered: false, regions: [], cropCodes: [], workGroupIds: [], version: 0, updatedAt: null }));
  fx.always("GET", "/api/farm/job-search/options", () => json(200, { crops: [], districts: [] }));
  await mount(); await openFarm(); await nav("MY");
  const headings=[...container.querySelectorAll(".farm-salary-section > h3, .farm-profile-editor-section > h3")].map(item=>item.textContent);
  assert.deepEqual(headings,["이력서·경력","맞춤 설정"]);
  assert.equal($(".farm-profile-tools"),null);
  assert.equal(container.querySelector('form[aria-label="이력서·경력"]'), null);
  assert.equal(container.querySelector('form[aria-label="서버 관심 조건 편집"]'), null);
  await press(byText(container, ".farm-profile-editor-section button", "이력서 수정"));
  assert.ok(container.querySelector('form[aria-label="이력서·경력"]'));
  await press(byText(container, ".farm-profile-menu-grid button", "맞춤 설정"));
  // 갱신(2026-12-04 맞춤 설정 서버 연결): 서버 편집기가 펼쳐진다.
  assert.ok(container.querySelector('form[aria-label="서버 관심 조건 편집"]'));
});
