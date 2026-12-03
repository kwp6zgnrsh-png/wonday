import assert from "node:assert/strict";
import { after, afterEach, test } from "node:test";
import { byText, click, flush, installDom, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const vite = await viteServer(); after(() => vite.close());
const { default: Form } = await vite.ssrLoadModule("/src/domains/insurance/components/PremiumPaymentForm.tsx");
let root, container, payments;
const policy = { name: "든든한 하루", from: "", to: "", installments: { monthlyPremium: 9900, paidInstallments: 7, totalInstallments: 12 } };
async function mount(paymentMethod, onConfirm = (...args) => payments.push(args)) {
  payments = [];
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await React.act(async () => { root.render(React.createElement(Form, { policy: { ...policy, paymentMethod }, availableHoneyMoney: 12000, onRegisterSalaryAccount() {}, onConfirm })); await flush(); });
}
const press = async button => { assert.ok(button); await React.act(async () => { click(button); await flush(); }); };
async function select(name, value) {
  const element = container.querySelector(`select[name="${name}"]`); assert.ok(element);
  await React.act(async () => { element.value = value; element.dispatchEvent(new Event("change", { bubbles: true })); await flush(); });
}
const method = name => press(container.querySelector(`input[name="premium-method"][value="${name}"]`));
const confirm = () => byText(container, "button", "선택한 방법으로 모의 납입");
afterEach(async () => { if (root) await React.act(async () => root.unmount()); container?.remove(); root = null; });

test("기존 납입 방법이 계좌이체여도 처음 열면 선택하지 않은 상태로 시작한다", async () => {
  await mount("계좌이체");
  assert.equal(container.querySelector('input[name="premium-method"]:checked'), null);
  assert.equal(container.querySelector(".premium-payment-details"), null);
  assert.equal(confirm().disabled, true);
  assert.deepEqual(payments, []);
});

test("자동이체는 계좌 선택과 동의 후에만 모의 납입을 기록한다", async () => {
  await mount(); await method("자동이체");
  assert.equal(confirm().disabled, true);
  assert.equal(container.querySelector('input[value="카드 결제"]'), null);
  await select("premium-bank", "우리은행");
  await select("premium-account", "salary");
  assert.equal(confirm().disabled, true);
  await press(container.querySelector('[name="premium-auto-debit-consent"]'));
  assert.equal(confirm().disabled, false);
  await select("premium-bank", "신한은행");
  assert.equal(confirm().disabled, true);
  assert.equal(container.querySelector('[name="premium-auto-debit-consent"]').checked, false);
  await select("premium-account", "savings");
  await press(container.querySelector('[name="premium-auto-debit-consent"]'));
  assert.match(container.querySelector(".premium-method-total").textContent, /9,900원/);
  await press(confirm());
  assert.deepEqual(payments, [["자동이체", 0]]);
});

test("계좌이체는 은행과 출금 계좌가 필요하고 은행을 바꾸면 계좌를 다시 선택한다", async () => {
  await mount(); await method("계좌이체");
  assert.equal(container.querySelector('[name="premium-account"]').disabled, true);
  await select("premium-bank", "우리은행");
  assert.equal(confirm().disabled, true);
  await select("premium-account", "salary");
  assert.equal(confirm().disabled, false);
  await select("premium-bank", "신한은행");
  assert.equal(confirm().disabled, true);
  assert.equal(container.querySelector('[name="premium-account"]').value, "");
  await select("premium-account", "savings");
  await press(confirm());
  assert.deepEqual(payments, [["계좌이체", 0]]);
});

test("간편결제는 체험 인증 후에만 가능하며 서비스·결제방식을 바꾸면 인증이 초기화된다", async () => {
  await mount(); await method("간편결제");
  await press(byText(container, ".premium-wallet-options button", "네이버페이"));
  assert.equal(confirm().disabled, true);
  await press(byText(container, "button", "체험 인증하기"));
  assert.equal(confirm().disabled, false);
  await press(byText(container, ".premium-wallet-options button", "카카오페이"));
  assert.equal(confirm().disabled, true);
  await press(byText(container, "button", "체험 인증하기"));
  await method("자동이체"); await method("간편결제");
  assert.equal(container.querySelector(".premium-wallet-auth"), null);
  assert.equal(confirm().disabled, true);
  await press(byText(container, ".premium-wallet-options button", "토스페이"));
  await press(byText(container, "button", "체험 인증하기"));
  await press(confirm());
  assert.deepEqual(payments, [["간편결제", 0]]);
});

test("꿀머니 전액 사용과 결제방식 전환 시 비활성 입력 제거를 유지한다", async () => {
  await mount(); await method("자동이체"); await method("꿀머니");
  assert.equal(container.querySelector('[name="premium-card-company"]'), null);
  assert.equal(confirm().disabled, true);
  await press(byText(container, "button", "보험료만큼 사용"));
  await press(confirm());
  assert.deepEqual(payments, [["꿀머니", 9900]]);
});


test("연속 제출과 처리 중 재제출은 납입을 한 번만 실행한다", async () => {
  let finish; let calls = 0;
  await mount(undefined, () => { calls++; return new Promise(resolve => { finish = resolve; }); });
  await method("꿀머니");
  await press(byText(container, "button", "보험료만큼 사용"));
  const form = container.querySelector("form");
  const submit = () => form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
  await React.act(async () => { submit(); submit(); await flush(); });
  assert.equal(calls, 1);
  assert.equal(confirm().disabled, true);
  assert.equal(container.querySelector("fieldset").disabled, true);
  await React.act(async () => { submit(); finish(); await flush(); });
  await React.act(async () => { submit(); await flush(); });
  assert.equal(calls, 1);
});

test("납입 실패 시 버튼을 다시 활성화해 재시도할 수 있다", async () => {
  let calls = 0;
  await mount(undefined, () => { calls++; if (calls === 1) return Promise.reject(new Error("failed")); });
  await method("꿀머니");
  await press(byText(container, "button", "보험료만큼 사용"));
  await press(confirm());
  assert.equal(confirm().disabled, false);
  assert.ok(container.querySelector('[role="alert"]'));
  await press(confirm());
  assert.equal(calls, 2);
  assert.equal(confirm().disabled, true);
});
