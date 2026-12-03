import assert from "node:assert/strict";
import { after, test } from "node:test";
import { installDom, viteServer, installFetch, json, flush, WORKER } from "./farm-login-support.mjs";
installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const vite = await viteServer(); after(() => vite.close());
const { ConsentDocument } = await vite.ssrLoadModule("/src/domains/insurance/components/PlatformPrivacyConsent.tsx");
const { platformDraftVersion, readPlatformDraft } = await vite.ssrLoadModule("/src/domains/insurance/model/platformConsentDraft.ts");
const { default: PlatformLink } = await vite.ssrLoadModule("/src/domains/insurance/components/InsurancePlatformLink.tsx");
const { default: SignupConsent } = await vite.ssrLoadModule("/src/domains/insurance/components/PlatformPrivacyConsent.tsx");

test("회원가입 체크는 MY와 동일한 전체 문서에서 동의하고 돌아와야 반영된다", async () => {
  const host=document.createElement('main');host.className='phone';document.body.append(host);
  const form=document.createElement('form');host.append(form);const root=createRoot(form);
  const press=async element=>{await React.act(async()=>element.click());};
  try{
    await React.act(async()=>root.render(React.createElement(SignupConsent)));
    const checkbox=form.querySelector('.check-row input');await press(checkbox);
    assert.equal(checkbox.checked,false);assert.ok(host.querySelector('.consent-document-viewer'));
    assert.equal(form.querySelector('.privacy-consent-pager'),null);
    assert.equal(readPlatformDraft(form,false),undefined);
    for(const input of host.querySelectorAll('.consent-choice-box input')){
      const label=input.getAttribute('aria-label');
      if((/^[ABC]\./.test(label)&&label.endsWith(' 동의함'))||(label.includes('[선택]')&&label.endsWith('동의하지 않음')))await press(input);
    }
    await press(host.querySelector('.consent-document-viewer footer button'));
    assert.equal(checkbox.checked,true);assert.equal(host.querySelector('.consent-document-viewer'),null);
    const draft=readPlatformDraft(form,false);assert.equal(draft.items['1-0'],true);assert.equal(draft.items['5-0'],false);
  }finally{await React.act(async()=>root.unmount());host.remove();}
});
test("회원가입과 MY가 공유하는 초안 뷰어는 첨부의 연간 가입·선택 사유 본문을 표시한다", async () => {
  const host = document.createElement("main"); host.className = "phone"; document.body.append(host);
  const target = document.createElement("div"); host.append(target); const root = createRoot(target);
  try {
    await React.act(async () => root.render(React.createElement(ConsentDocument, { host, onClose() {} })));
    const paper = host.querySelector(".consent-document-paper");
    assert.equal(paper.querySelectorAll("article").length, 8);
    for (const text of ["검토용 초안 v0.2", "1년 가입·12개월 분납", "R1", "R2", platformDraftVersion]) assert.ok(paper.textContent.includes(text), text);
    assert.equal(paper.querySelector("script"), null);
    assert.equal(host.querySelector("footer button").textContent, "동의하기");
  } finally { await React.act(async () => root.unmount()); host.remove(); }
});
test("개정 초안은 이전 버전의 선택을 재사용하지 않는다", () => {
  const form = document.createElement("form"), input = document.createElement("input");
  input.name = "platformConsentDraft"; form.append(input);
  const draft = { enabled: true, items: { "1-0": true, "2-0": true, "3-0": true } };
  for (const version of ["farm-platform-v2-draft", "farm-platform-v3-draft"]) {
    input.value = JSON.stringify({ ...draft, version }); assert.throws(() => readPlatformDraft(form, false));
  }
  input.value = JSON.stringify({ ...draft, version: platformDraftVersion });
  assert.equal(readPlatformDraft(form, false).version, "farm-platform-v4-draft");
});

test("초안 동의 완료는 MY 체크에 반영되고 다시 열어도 항목 선택을 유지한다", async () => {
  const fx=installFetch();fx.always('GET','/api/insurance/platform/link',json(200,{linked:false,consentRequired:true,requiredConsentVersion:'farm-platform-v1',consentVersion:null,consentedAt:null}));
  const host=document.createElement('main');host.className='phone';document.body.append(host);const root=createRoot(host);
  const press=async element=>{await React.act(async()=>{element.click();await flush();});};
  try {
    await React.act(async()=>{root.render(React.createElement(PlatformLink,{member:WORKER,onStatus(){},onSessionCheck(){}}));await flush(10);});
    const checkbox=host.querySelector('[name=platformConsentAccepted]');await press(checkbox);
    for(const input of host.querySelectorAll('.consent-choice-box input')){
      const label=input.getAttribute('aria-label');
      if((/^[ABC]\./.test(label)&&label.endsWith(' 동의함'))||(label.includes('[선택]')&&label.endsWith('동의하지 않음')))await press(input);
    }
    await press(host.querySelector('.consent-document-viewer footer button'));
    assert.equal(checkbox.checked,true);assert.equal(host.querySelector('.consent-document-viewer'),null);
    await press(checkbox);await press(checkbox);
    assert.equal(host.querySelector('[data-consent-choice="1-0"] input').checked,true);
    assert.equal(fx.calls.filter(call=>call.method==='POST').length,0);
  }finally{await React.act(async()=>root.unmount());host.remove();}
});

test("스크롤 없이도 필수 동의함 선택으로 완료하며 미동의 선택칸으로 이동한다", async () => {
  const host=document.createElement("main"),target=document.createElement("div");host.append(target);document.body.append(host);
  const root=createRoot(target);let closed=0;
  const press=async element=>{await React.act(async()=>element.click());};
  try {
    await React.act(async()=>root.render(React.createElement(ConsentDocument,{host,onClose(){closed++;}})));
    let moved=false;host.querySelector('[data-consent-choice="1-0"]').scrollIntoView=()=>{moved=true;};
    await press(host.querySelector('footer button'));
    assert.equal(moved,true);assert.equal(closed,0);
    assert.equal(document.activeElement,host.querySelector('[data-consent-section="1"] input'));
    assert.equal(host.querySelector('.consent-section-check'),null);
    assert.equal(host.querySelectorAll('.consent-choice-box').length,7);
    await press(host.querySelector('[data-consent-choice="1-0"] input:last-of-type'));
    for(const input of host.querySelectorAll('.consent-choice-box input'))if(/^[ABC]\./.test(input.getAttribute('aria-label'))&&input.getAttribute('aria-label').endsWith(' 동의함'))await press(input);
    await press(host.querySelector('footer button'));assert.equal(closed,0);
    assert.match(host.querySelector('footer [role="alert"]').textContent,/선택 항목/);
    for(const input of host.querySelectorAll('.consent-choice-box input'))if(input.getAttribute('aria-label').includes('[선택]')&&input.getAttribute('aria-label').endsWith('동의하지 않음'))await press(input);
    await press(host.querySelector('footer button'));assert.equal(closed,1);
  } finally {await React.act(async()=>root.unmount());host.remove();}
});
