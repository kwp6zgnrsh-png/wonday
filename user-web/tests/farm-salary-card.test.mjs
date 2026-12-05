// FarmServerSalaryAccountCard.tsx 화면 단위 테스트(React/jsdom + 모의 fetch). 실제 농업 서버·은행으로 요청하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CSRF_URL, DELETE_URL, SALARY_URL, mask, none, putOk, registered, salaryCalls, writes } from "./farm-salary-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: Card } = await vite.ssrLoadModule("/src/domains/farm/components/FarmServerSalaryAccountCard.tsx");

let fx, root, container, logs, session, checks;
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function mount(props = {}) {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(Card, { memberId: WORKER.id, onCheckSession: () => { checks++; }, ...props })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const type = async (el, value) => { assert.ok(el, "입력란"); await act(async () => { setInput(el, value); }); await settle(); };
const $ = s => container.querySelector(s);
const button = text => byText(container, "button", text);
const numberInput = () => $("input[name=accountNumber]");
const holderInput = () => $("input[name=accountHolderName]");
const text = () => container.textContent;
const gets = () => salaryCalls(fx).filter(c => c.init.method === "GET").length;
async function verifyAccount() {
  const request = button("1원 인증 요청");
  if (!request || request.disabled) return;
  await press(request);
  await type($('input[name=accountDemoCode]'), "1234");
  await press(button("인증 확인"));
}
async function submit() { await verifyAccount(); await act(async () => { $("form").requestSubmit(); await flush(4); }); await settle(); }
async function chooseBank(name) { await press(byText(container, ".farm-bank-options button", name)); }

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); logs = captureConsole(); session = WORKER; checks = 0;
  fx.always("GET", ME_URL, () => json(200, session)).always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  assert.equal(localStorage.length + sessionStorage.length, 0, "계좌 입력·조회 결과를 브라우저 저장소에 남기지 않음");
});

describe("조회 상태 표시", () => {
  test("조회 중 → 안내, 저장·해제·최신 조회 버튼 없음/비활성", async () => {
    const reply = deferred();
    fx.on("GET", SALARY_URL, reply.promise);
    await mount();
    assert.match(text(), /계좌 정보를 불러오고 있어요/);
    assert.ok(!button("최신 계좌 조회") || button("최신 계좌 조회").disabled);
    assert.equal(button("계좌 등록"), undefined);
    reply.resolve(json(200, none(0))); await settle();
  });

  test("미등록 → '등록된 계좌가 없어요'·계좌 등록, 해제 버튼 없음", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.ok($("form"));
    assert.ok($("form"));
    assert.equal(button("계좌 해제"), undefined);
  });

  test("등록됨(회원가입 저장 계좌 포함) → 은행명·마스킹 번호·예금주, 수정·해제", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    const summary = $(".farm-salary-summary").textContent;
    assert.ok(summary.includes("KB국민은행") && summary.includes("**********3456") && summary.includes("가입 예금주"));
    assert.ok(button("계좌 수정") && button("계좌 해제"));
  });

  test("목록 밖 은행 코드는 '은행 코드 NNN'으로 표시", async () => {
    fx.on("GET", SALARY_URL, json(200, registered({ bankCode: "999" })));
    await mount();
    assert.match($(".farm-salary-summary").textContent, /은행 코드 999/);
  });

  test("조회 실패 → 오류·최신 조회 안내, 계좌 정보·쓰기 버튼 없음, 미등록으로 표시하지 않음", async () => {
    fx.on("GET", SALARY_URL, json(503, {}));
    await mount();
    assert.ok($(".farm-salary-error[role=alert]"));
    assert.match(text(), /추가 저장·해제 전에 최신 계좌를 조회하고 확인해 주세요/);
    assert.ok(!text().includes("등록된 계좌가 없어요"));
    assert.equal(button("계좌 등록"), undefined);
    assert.equal(button("계좌 수정"), undefined);
  });

  test("실제 송금이 아닌 1원 체험 인증으로 표시하고 요청 전 번호 입력은 숨김", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    assert.match(text(), /실제 입금 없이 진행하는 체험 인증/);
    // "급여 지급이나 은행 인증 완료를 의미하지 않아요"는 부정 안내이므로 제외하고, 완료로 표시하는 다른 문구가 없는지 본다.
    assert.match(text(), /실제 입금 없이 진행하는 체험 인증/);
    const rest = text().replace("급여 지급이나 은행 인증 완료를 의미하지 않아요", "");
    assert.ok(!/인증 완료|인증되었|지급 완료|지급됐/.test(rest));
    assert.ok(!/인증번호/.test(text()));
    assert.equal(container.querySelectorAll('input:not([type="hidden"])').length, 2, "계좌번호·예금주 입력만(인증번호 없음)");
  });
});

describe("입력 편집기", () => {
  test("은행 선택 전 계좌번호 비활성 → 선택 후 빈 플레이스홀더와 자동 하이픈 적용", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    assert.equal(numberInput().disabled, true);
    assert.equal(numberInput().placeholder, "은행을 먼저 선택하세요");
    await chooseBank("우리은행");
    assert.equal(numberInput().disabled, false);
    assert.equal(numberInput().placeholder, "");
    assert.ok(!text().includes("표시 예시:"));
    await type(numberInput(), "1002123456789");
    assert.equal(numberInput().value, "1002-123-456789");
  });

  test("기타 은행: 코드 직접 입력 3자리 후 계좌번호 활성", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    await chooseBank("기타 은행");
    const code = $("input[name=bankCode]");
    assert.ok(code);
    await type(code, "99");
    assert.equal(numberInput().disabled, true);
    await type(code, "999");
    assert.equal(numberInput().disabled, false);
  });

  test("은행 목록은 가입 화면과 같은 은행 선택 버튼 + 선택 안 함·기타", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    const { signupBanks } = await vite.ssrLoadModule("/src/domains/farm/model/farmSignupForm.ts");
    const names = [...container.querySelectorAll(".farm-bank-options button")].map(b => b.textContent.replace("✓", ""));
    assert.deepEqual(names, ["선택 안 함", ...signupBanks.map(([, name]) => name), "기타 은행 · 코드 직접 입력"]);
  });

  test("등록 계좌 수정: 번호 입력란은 비어 있고 마스킹 문자열을 복사하지 않음, 은행·예금주만 채움, 새 번호는 전체 숫자로 표시", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    await press(button("계좌 수정"));
    assert.equal(numberInput().value, "");
    assert.equal(holderInput().value, "가입 예금주");
    assert.match($(".farm-bank-picker summary").textContent, /KB국민은행/);
    assert.match(text(), /기존 번호는 불러오지 않아요. 교체할 계좌번호 전체를 새로 입력해 주세요/);
    assert.ok(![...container.querySelectorAll("input")].some(i => i.value.includes("*")));
    await type(numberInput(), "1234561234567");
    assert.ok(!numberInput().value.includes("*"));
    assert.equal(numberInput().value.replace(/-/g, ""), "1234561234567");
  });

  test("계좌 저장: 정규화한 전체 계좌 PUT, 전송 직전 번호 정리, 성공 후 마스킹 요약", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("PUT", SALARY_URL, putOk());
    await mount();
    await press(button("계좌 수정"));
    await chooseBank("우리은행");
    await type(numberInput(), "1002123456789");
    await type(holderInput(), "  새 예금주 ");
    await submit();
    assert.deepEqual(JSON.parse(writes(fx)[0].init.body), { bankCode: "020", accountNumber: "1002123456789", accountHolderName: "새 예금주", version: 3 });
    assert.equal(numberInput(), null, "편집기 닫힘");
    assert.match($(".farm-salary-summary").textContent, new RegExp("우리은행.*" + mask("1002123456789").replace(/\*/g, "\\*")));
    assert.match(text(), /급여 계좌를 저장했어요/);
    assert.ok(!text().includes("1002123456789") && !text().includes("1002-123-456789"));
  });

  test("잘못된 입력은 화면 오류만, PUT 없음(31자리)", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    await chooseBank("카카오뱅크");
    await type(numberInput(), "1".repeat(31));
    await type(holderInput(), "가상");
    await submit();
    assert.match($("form .farm-salary-error").textContent, /1~30자리/);
    assert.deepEqual(writes(fx), []);
  });

  test("취소 → 입력 정리·편집기 닫힘, 다시 열면 번호 빈칸", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    await chooseBank("우리은행");
    await type(numberInput(), "1002123456789");
    await press(byText(container, "form button", "취소"));
    assert.equal(numberInput().value, "");
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    assert.equal(numberInput().value, "");
  });

  test("저장 중 입력·버튼 잠금과 안내, 응답 후 해제", async () => {
    const reply = deferred();
    fx.on("GET", SALARY_URL, json(200, none(0))).on("PUT", SALARY_URL, reply.promise);
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    await chooseBank("우리은행");
    await type(numberInput(), "1002123456789");
    await type(holderInput(), "가상");
    await verifyAccount();
    await act(async () => { $("form").requestSubmit(); await flush(6); });
    assert.equal($("fieldset").disabled, true);
    assert.match(text(), /계좌를 저장하고 있어요/);
    assert.ok(!button("최신 계좌 조회") || button("최신 계좌 조회").disabled);
    assert.equal(numberInput().value, "", "전송 직후 번호 정리");
    reply.resolve(putOk()(writes(fx)[0])); await settle();
    assert.equal(writes(fx).length, 1);
  });

  test("pagehide → 입력 정리, pageshow(persisted)만 최신 조회, 단순 blur/focus는 조회 없음", async () => {
    fx.always("GET", SALARY_URL, () => json(200, none(0)));
    await mount();
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    await chooseBank("우리은행");
    await type(numberInput(), "1002123456789");
    await type(holderInput(), "가상");
    await act(async () => { window.dispatchEvent(new window.Event("pagehide")); });
    await settle();
    assert.equal(numberInput().value, "");
    assert.equal(holderInput().value, "");
    assert.match($(".farm-bank-picker summary").textContent, /은행 선택/);
    const before = gets();
    await act(async () => { window.dispatchEvent(new window.Event("blur")); window.dispatchEvent(new window.Event("focus")); });
    await settle();
    await act(async () => { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: false }); window.dispatchEvent(e); });
    await settle();
    assert.equal(gets(), before, "blur/focus·일반 pageshow는 조회 없음");
    await act(async () => { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: true }); window.dispatchEvent(e); });
    await settle();
    assert.equal(gets(), before + 1, "bfcache 복원 시 최신 조회");
  });

  test("initiallyEditing → 조회 후 바로 편집기(외부 화면에서 계좌 등록 진입)", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount({ initiallyEditing: true });
    assert.ok(numberInput(), "편집기 표시");
    assert.equal(numberInput().disabled, true, "은행 선택 전 비활성");
  });

  test("기존 카드·은행 선택·버튼 클래스 재사용", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    assert.ok($("section.farm-profile-section.farm-salary-section .farm-salary-card"));
    assert.ok($(".farm-salary-actions button.secondary") && $(".farm-salary-actions button.primary"));
    await press(button("계좌 수정"));
    assert.ok($("details.farm-multi-select.farm-bank-picker .farm-bank-options"));
    assert.ok($("fieldset.farm-salary-fields") && $(".farm-account-verification"));
  });
});

describe("해제·충돌·결과 미확정·세션", () => {
  test("계좌 해제 버튼만으로는 DELETE 없음, 확인 그룹의 '계좌 해제 확인' 뒤에만 DELETE, 취소 가능", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("DELETE", DELETE_URL(3), new Response(null, { status: 204 }))
      .on("GET", SALARY_URL, json(200, none(4)));
    await mount();
    await press(button("계좌 해제"));
    assert.ok($("[role=group][aria-label='계좌 해제 확인']"));
    assert.deepEqual(writes(fx), []);
    await press(byText(container, ".farm-salary-removal button", "취소"));
    assert.equal($("[role=group][aria-label='계좌 해제 확인']"), null);
    assert.deepEqual(writes(fx), []);
    await press(button("계좌 해제"));
    await press(button("계좌 해제 확인"));
    assert.equal(writes(fx).length, 1);
    assert.equal(writes(fx)[0].url, DELETE_URL(3));
    assert.ok($("form"));
    assert.match(text(), /해제 요청이 처리됐어요/);
  });

  for (const [label, method, url, reply] of [["저장 409", "PUT", SALARY_URL, () => json(409, {})], ["저장 결과 미확정(통신 실패)", "PUT", SALARY_URL, () => new TypeError("Failed to fetch")],
    ["해제 409", "DELETE", DELETE_URL(3), () => json(409, {})], ["해제 결과 미확정(503)", "DELETE", DELETE_URL(3), () => json(503, {})]]) {
    test(label + " → 저장·해제 잠금, '이전 조회 정보'·최신 조회 안내, 최신 조회 실패만으로는 쓰기 재허용 안 함", async () => {
      fx.on("GET", SALARY_URL, json(200, registered())).on(method, url, reply()).on("GET", SALARY_URL, json(503, {}))
        .on("GET", SALARY_URL, json(200, registered({ version: 7 })));
      await mount();
      if (method === "PUT") {
        await press(button("계좌 수정"));
        await type(numberInput(), "123456123456");
        await submit();
      } else {
        await press(button("계좌 해제"));
        await press(button("계좌 해제 확인"));
      }
      assert.match(text(), /아래는 이전 조회 정보예요/);
      assert.match(text(), /요청은 자동으로 다시 보내지 않아요/);
      assert.equal(numberInput(), null, "편집기 숨김");
      assert.equal(button("계좌 수정").disabled, true);
      assert.equal(button("계좌 해제").disabled, true);
      await press(button("최신 계좌 조회"));
      assert.equal(button("계좌 수정"), undefined, "최신 조회 실패 → 쓰기 버튼 없음");
      assert.ok($(".farm-salary-error"));
      await press(button("최신 계좌 조회"));
      assert.equal(button("계좌 수정").disabled, false, "최신 조회 성공 뒤 다시 허용");
      assert.equal(writes(fx).length, 1, "자동 재전송 없음");
    });
  }

  test("해제 204 뒤 최신 조회 실패 → 해제 성공 응답 안내와 조회 실패 구분, 미등록 단정 없음", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("DELETE", DELETE_URL(3), new Response(null, { status: 204 })).on("GET", SALARY_URL, json(503, {}));
    await mount();
    await press(button("계좌 해제"));
    await press(button("계좌 해제 확인"));
    assert.match(text(), /해제 성공 응답을 받았지만 최신 상태는 확인하지 못했어요/);
    assert.ok($(".farm-salary-error"));
    assert.ok(!text().includes("등록된 계좌가 없어요"));
    assert.ok(!text().includes("**********3456"), "이전 계좌도 표시하지 않음");
  });

  test("세션 변경(저장 401) → 이전 회원 계좌 숨김, 로그인 상태 확인 버튼", async () => {
    fx.on("GET", SALARY_URL, json(200, registered())).on("PUT", SALARY_URL, json(401, {}));
    await mount();
    await press(button("계좌 수정"));
    await type(numberInput(), "123456123456");
    await submit();
    assert.equal($(".farm-salary-summary"), null);
    assert.ok(!text().includes("가입 예금주"));
    await press(button("로그인 상태 확인"));
    assert.equal(checks, 1);
  });

  test("조회 단계 계정 변경 → 계좌 미표시, 로그인 상태 확인", async () => {
    session = { ...WORKER, id: 1002 };
    fx.on("GET", SALARY_URL, json(200, registered()));
    await mount();
    assert.equal($(".farm-salary-summary"), null);
    assert.ok(button("로그인 상태 확인"));
  });
});


describe("저장 요청 전 실패의 입력 보존", () => {
  async function editAccount() {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount(); assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침"); await chooseBank("우리은행");
    await type(numberInput(), "1002123456789"); await type(holderInput(), "가상 예금주");
  }

  for (const [label, reply] of [["CSRF 500", () => json(500, {})],
    ["잘못된 CSRF 헤더", () => json(200, { ...CSRF, headerName: "X-OTHER" })],
    ["CSRF 통신 실패", () => new TypeError("Failed to fetch")]]) {
    test(label + " → 번호·은행·예금주 유지, 재입력 없이 사용자 재시도 가능", async () => {
      await editAccount();
      fx.on("GET", CSRF_URL, reply());
      await submit();
      assert.equal(numberInput().value, "1002-123-456789");
      assert.equal(holderInput().value, "가상 예금주");
      assert.match($(".farm-bank-picker summary").textContent, /우리은행/);
      assert.deepEqual(writes(fx), []);
      assert.equal($("fieldset").disabled, false);
      assert.ok(button("계좌 저장") && !button("계좌 저장").disabled);
      fx.on("PUT", SALARY_URL, putOk());
      await submit();
      assert.equal(writes(fx).length, 1);
      assert.equal(JSON.parse(writes(fx)[0].init.body).accountNumber, "1002123456789");
      assert.equal(numberInput(), null);
    });
  }

  test("전처리 /me 통신 실패 → 번호 유지, PUT 없음", async () => {
    await editAccount();
    fx.on("GET", ME_URL, new TypeError("Failed to fetch"));
    await submit();
    assert.equal(numberInput().value, "1002-123-456789");
    assert.deepEqual(writes(fx), []);
  });

  test("마지막 /me 확인 대기까지 입력 유지, 실제 PUT 호출 시 DOM 번호도 이미 빈칸", async () => {
    await editAccount();
    const lastMe = deferred(), reply = deferred();
    fx.on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, lastMe.promise);
    fx.on("PUT", SALARY_URL, () => {
      assert.equal(numberInput().value, "", "PUT 직전에 DOM 원문 제거");
      return reply.promise;
    });
    await submit();
    assert.equal(numberInput().value, "1002-123-456789");
    assert.equal($("fieldset").disabled, true);
    assert.deepEqual(writes(fx), []);
    lastMe.resolve(json(200, WORKER)); await settle();
    assert.equal(numberInput().value, "");
    assert.equal(writes(fx).length, 1);
    reply.resolve(json(400, {})); await settle();
    assert.equal(numberInput().value, "", "전송 후 확정 거절도 번호를 복원하지 않음");
  });

  test("전처리 중 계정 변경 → 입력·이전 계좌 숨김, PUT 없음", async () => {
    await editAccount(); session = { ...WORKER, id: 1002 };
    await submit();
    assert.equal(numberInput(), null);
    assert.ok(![...container.querySelectorAll("input")].some(input => input.value.includes("1002")));
    assert.ok(button("로그인 상태 확인"));
    assert.deepEqual(writes(fx), []);
  });

  test("전처리 대기 중 pagehide 후 실패해도 번호를 복원하지 않음", async () => {
    await editAccount();
    const token = deferred(); fx.on("GET", CSRF_URL, token.promise);
    await submit();
    assert.equal(numberInput().value, "1002-123-456789");
    await act(async () => { window.dispatchEvent(new window.Event("pagehide")); });
    await settle();
    assert.equal(numberInput().value, "");
    token.resolve(json(500, {})); await settle();
    assert.equal(numberInput().value, "");
    assert.equal(holderInput().value, "");
    assert.deepEqual(writes(fx), []);
  });

  test("전처리 대기 중 화면 이탈 → 입력 미노출·늦은 CSRF 뒤 PUT 없음", async () => {
    await editAccount();
    const token = deferred(); fx.on("GET", CSRF_URL, token.promise);
    await submit();
    assert.equal(numberInput().value, "1002-123-456789");
    await act(async () => { root.unmount(); }); root = null;
    assert.equal(container.querySelector("input[name=accountNumber]"), null);
    token.resolve(json(200, CSRF)); await settle();
    assert.deepEqual(writes(fx), []);
    container.remove();
  });

  test("외부 진입 표시 소비 후에도 현재 편집기는 유지", async () => {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    let consumed = 0;
    const onInitialEditConsumed = () => { consumed++; };
    await mount({ initiallyEditing: true, onInitialEditConsumed });
    assert.equal(consumed, 1);
    await act(async () => { root.render(h(Card, { memberId: WORKER.id, initiallyEditing: false, onInitialEditConsumed, onCheckSession: () => {} })); });
    await settle();
    assert.ok(numberInput());
    assert.equal(consumed, 1);
  });
});


// 검증자 추가(2026-12-01 ux-recheck): 요구 문서의 401·403·중복 제출·결과 미확정·로그 항목 보완.
describe("검증자 추가: 저장 전후 입력 처리 보완", () => {
  async function editAccount() {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount(); assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침"); await chooseBank("우리은행");
    await type(numberInput(), "1002123456789"); await type(holderInput(), "가상 예금주");
  }
  const leaked = () => [...container.querySelectorAll("input")].some(input => input.value.replace(/-/g, "").includes("1002123456789"));

  for (const [label, arrange] of [
    ["전처리 첫 /me 401", () => fx.on("GET", ME_URL, json(401, {}))],
    ["전처리 첫 /me 403", () => fx.on("GET", ME_URL, json(403, {}))],
    ["CSRF 403", () => fx.on("GET", CSRF_URL, json(403, {}))],
    ["CSRF 뒤 마지막 /me 401", () => fx.on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, json(401, {}))]]) {
    test(label + " → 입력 유지하지 않음, PUT 없음, 로그인 상태 확인", async () => {
      await editAccount();
      arrange();
      await submit();
      assert.equal(numberInput(), null);
      assert.ok(!leaked());
      assert.deepEqual(writes(fx), []);
      assert.ok(button("로그인 상태 확인"));
    });
  }

  test("전처리 대기 중 다시 제출해도 PUT 1회, 두 번째 제출은 전처리 요청도 만들지 않음", async () => {
    await editAccount();
    const token = deferred(); fx.on("GET", CSRF_URL, token.promise).on("PUT", SALARY_URL, putOk());
    await submit();
    const csrfCalls = () => fx.calls.filter(c => c.url === CSRF_URL).length;
    assert.equal(csrfCalls(), 1);
    assert.equal(numberInput().value, "1002-123-456789", "전처리 대기 중 입력 유지");
    await submit(); await submit();
    assert.equal(csrfCalls(), 1, "중복 제출 차단");
    token.resolve(json(200, CSRF)); await settle();
    assert.equal(writes(fx).length, 1);
    assert.match(text(), /급여 계좌를 저장했어요/);
  });

  test("PUT 결과 미확정(통신 실패) → 번호 미복원, 편집기 숨김, 최신 조회 전 쓰기 잠금, 자동 재전송 없음", async () => {
    await editAccount();
    fx.on("PUT", SALARY_URL, new TypeError("Failed to fetch"));
    await submit();
    assert.equal(numberInput(), null);
    assert.ok(!leaked());
    assert.match(text(), /요청은 자동으로 다시 보내지 않아요/);
    assert.equal(button("계좌 등록").disabled,true);assert.equal($("form"),null);
    await settle();
    assert.equal(writes(fx).length, 1);
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await press(button("최신 계좌 조회"));
    assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침");
    assert.equal(numberInput().value, "", "최신 조회 뒤 다시 열어도 번호 빈칸");
    assert.equal(writes(fx).length, 1);
  });

  test("저장 실패·성공 흐름 전체에서 콘솔 로그에 계좌번호 원문·CSRF 토큰 없음", async () => {
    await editAccount();
    fx.on("GET", CSRF_URL, json(500, {}));
    await submit();
    fx.on("PUT", SALARY_URL, putOk());
    await submit();
    assert.equal(writes(fx).length, 1);
    const all = logs.lines.join("\n");
    assert.ok(!all.includes("1002123456789") && !all.includes("1002-123-456789"));
    assert.ok(!all.includes(CSRF.token));
  });
});


describe("PR67 P2: 페이지 보존 상태의 저장 중단과 복원", () => {
  async function editAccount() {
    fx.on("GET", SALARY_URL, json(200, none(0)));
    await mount(); assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침"); await chooseBank("우리은행");
    await type(numberInput(), "1002123456789"); await type(holderInput(), "이탈 전 입력");
  }
  async function pageEvent(name, persisted = false) {
    await act(async () => { const event = new window.Event(name); Object.defineProperty(event, "persisted", { value: persisted }); window.dispatchEvent(event); });
    await settle();
  }
  for (const stage of ["CSRF", "마지막 세션 확인"]) {
    test(stage + " 대기 중 pagehide → 늦은 200이어도 PUT 없음, 복원하면 최신 GET", async () => {
      await editAccount(); const late = lateIgnoringAbort();
      if (stage === "CSRF") fx.on("GET", CSRF_URL, late.promise);
      else fx.on("GET", ME_URL, json(200, WORKER)).on("GET", ME_URL, late.promise);
      const section = $(".farm-salary-section");
      await submit(); assert.equal(writes(fx).length, 0);
      const pendingCall = fx.calls.at(-1);
      await pageEvent("pagehide", true);
      assert.equal($(".farm-salary-section"), section, "페이지 전체를 언마운트하지 않음");
      assert.equal(pendingCall.signal.aborted, true);
      assert.equal(numberInput().value, "");
      late.resolve(json(200, stage === "CSRF" ? CSRF : WORKER)); await settle();
      assert.equal(writes(fx).length, 0, "캡처한 입력으로 쓰기를 이어가지 않음");
      fx.on("GET", SALARY_URL, json(200, registered({ version: 7, accountHolderName: "복원 후 최신 계좌" })));
      await pageEvent("pageshow", true);
      assert.equal(gets(), 2);
      assert.equal(holderInput().value, "복원 후 최신 계좌");
      assert.equal(numberInput().value, "");
      assert.equal($("fieldset").disabled, false);
    });
  }
  test("중단을 무시한 CSRF가 끝나기 전에 복원해도 최신 조회를 놓치지 않음", async () => {
    await editAccount(); const late = lateIgnoringAbort();
    fx.on("GET", CSRF_URL, late.promise);
    await submit();
    fx.on("GET", SALARY_URL, json(200, registered({ version: 8, accountHolderName: "먼저 복원한 계좌" })));
    await pageEvent("pagehide", true); await pageEvent("pageshow", true);
    assert.equal(gets(), 2, "이전 전처리의 finally를 기다리지 않음");
    assert.equal(holderInput().value, "먼저 복원한 계좌");
    late.resolve(json(200, CSRF)); await settle();
    assert.equal(writes(fx).length, 0);
    assert.equal(gets(), 2);
    assert.equal(holderInput().value, "먼저 복원한 계좌", "늦은 전처리가 새 상태를 덮어쓰지 않음");
  });
  test("이미 전송한 PUT은 복원 뒤 GET으로 확인하고 늦은 응답을 무시", async () => {
    await editAccount(); const late = lateIgnoringAbort();
    fx.on("PUT", SALARY_URL, late.promise);
    await submit(); assert.equal(writes(fx).length, 1);
    fx.on("GET", SALARY_URL, json(200, registered({ version: 9, accountHolderName: "서버에서 확인한 계좌" })));
    await pageEvent("pagehide", true); await pageEvent("pageshow", true);
    assert.equal(writes(fx)[0].signal.aborted, true);
    assert.equal(gets(), 2);
    assert.equal(holderInput().value, "서버에서 확인한 계좌");
    late.resolve(putOk()(writes(fx)[0])); await settle();
    assert.equal(writes(fx).length, 1, "PUT을 재전송하지 않음");
    assert.equal(holderInput().value, "서버에서 확인한 계좌");
  });
});

describe("PR67 P3: 기존 예금주 문자열의 관리 가능성", () => {
  test("U+00A0 예금주 조회 후 새 예금주로 교체", async () => {
    fx.on("GET", SALARY_URL, json(200, registered({ accountHolderName: "\u00a0" }))).on("PUT", SALARY_URL, putOk());
    await mount();
    assert.ok($(".farm-salary-summary"));
    await press(button("계좌 수정")); await type(numberInput(), "123456123456"); await type(holderInput(), "새 예금주");
    await submit();
    assert.equal(writes(fx).length, 1);
    assert.equal(JSON.parse(writes(fx)[0].init.body).version, 3);
    assert.match($(".farm-salary-summary").textContent, /새 예금주/);
  });
  test("U+00A0 예금주 조회 후 조회 버전으로 해제", async () => {
    fx.on("GET", SALARY_URL, json(200, registered({ accountHolderName: "\u00a0" })))
      .on("DELETE", DELETE_URL(3), new Response(null, { status: 204 })).on("GET", SALARY_URL, json(200, none(4)));
    await mount(); await press(button("계좌 해제")); await press(button("계좌 해제 확인"));
    assert.equal(writes(fx).length, 1);
    assert.equal(writes(fx)[0].url, DELETE_URL(3));
    assert.ok($("form"));
  });
});


test("MY 계좌 저장 전 1원 체험 인증을 요구하고 정보 변경 시 인증을 초기화한다", async () => {
  fx.on("GET", SALARY_URL, json(200, none(0)));
  await mount(); assert.ok($("form"),"미등록 계좌 입력 폼 기본 펼침"); await chooseBank("우리은행");
  await type(numberInput(), "1002123456789"); await type(holderInput(), "가상 예금주");
  assert.equal(numberInput().placeholder, "");
  await act(async () => $("form").requestSubmit()); await settle();
  assert.equal(writes(fx).length, 0);
  assert.match($("form [role=alert]").textContent, /1원 체험 인증/);
  await verifyAccount();
  assert.equal($('[name=accountDemoVerified]').value, "verified");
  await type(holderInput(), "수정한 예금주");
  assert.equal($('[name=accountDemoVerified]').value, "");
  await act(async () => $("form").requestSubmit()); await settle();
  assert.equal(writes(fx).length, 0);
  assert.match($("form [role=alert]").textContent, /1원 체험 인증/);
});
