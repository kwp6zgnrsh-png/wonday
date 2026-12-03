import DemoSmsVerification from "../../../shared/components/DemoSmsVerification";
import DemoAccountVerification from "../../../shared/components/DemoAccountVerification";
import { useEffect, useRef, useState } from "react";
import { FarmAuthError, signupFarm } from "../api/farmAuthApi";
import type { FarmSignupResult } from "../api/farmAuthApi";
import type { FarmNationality } from "../model/farmRegistration";
import { formatSignupAccount, readFarmSignup, signupBanks } from "../model/farmSignupForm";

export default function FarmSignup({
  initialRole,
  onRegister,
  onCancel,
}: {
  initialRole: string;
  onRegister: (member: FarmSignupResult, password: string) => void | Promise<void>;
  onCancel: () => void;
}) {
  const [memberRole, setMemberRole] = useState(initialRole);
  const [nationality, setNationality] = useState<FarmNationality>("내국인");
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [autoFill, setAutoFill] = useState(false);
  const [visibleStep, setVisibleStep] = useState(0);
  const [includeAccount, setIncludeAccount] = useState(false);
  const [bank, setBank] = useState("");
  const [customBank, setCustomBank] = useState("");
  const [accountNumber, setAccountNumber] = useState("");
  const [accountHolder, setAccountHolder] = useState("");
  const [errorStatus, setErrorStatus] = useState<number | null>(null);
  const active = useRef<AbortController | null>(null);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; active.current?.abort(); };
  }, []);
  const bankCode = bank === "custom" ? customBank : bank;
  const bankReady = /^[0-9]{3}$/.test(bankCode);

  const identityLabel =
    nationality === "내국인" ? "주민등록번호" : "외국인등록번호";

  return (
    <section className="farm-signup" aria-labelledby="farm-signup-title">

      <form
        aria-busy={submitting}
        onChange={(event) => {
          const form = event.currentTarget;
          const stages = [
            ["memberName"],
            ["memberPhone"],
            ["identityFront", "identityBack"],
            ["memberId"],
            ["newPassword"],
            ["confirmPassword"],
          ];
          const names = stages[visibleStep];
          if (!names) return;

          const ready = names.every((name) => {
            const field = form.elements.namedItem(name) as HTMLInputElement;
            return field.value.trim() && field.checkValidity();
          });
          const password = form.elements.namedItem(
            "newPassword",
          ) as HTMLInputElement;
          const confirm = form.elements.namedItem(
            "confirmPassword",
          ) as HTMLInputElement;

          if (visibleStep === 1) return;
          if (
            ready &&
            (visibleStep !== 5 || password.value === confirm.value)
          ) {
            setVisibleStep((value) => value + 1);
          }
        }}
        onSubmit={async (event) => {
          event.preventDefault();
          if (active.current || visibleStep < 6) return;
          const form = event.currentTarget;
          const data = new FormData(form);
          if (data.get("smsVerified") !== "verified") {
            setErrorStatus(null);
            return setError("전화번호 체험 인증을 완료해 주세요.");
          }
          let input;
          try { input = readFarmSignup(data); }
          catch (failure) {
            setError(failure instanceof Error ? failure.message : "입력한 정보를 확인해 주세요.");
            setErrorStatus(null);
            return;
          }
          if (includeAccount && data.get("accountDemoVerified") !== "verified") {
            setErrorStatus(null);
            return setError("급여 수령 계좌의 1원 체험 인증을 완료해 주세요.");
          }
          const controller = new AbortController();
          active.current = controller;
          setSubmitting(true);
          setError("");
          setErrorStatus(null);
          try {
            const member = await signupFarm(input, controller.signal);
            if (!mounted.current || controller.signal.aborted) return;
            form.reset();
            await onRegister(member, input.password);
          } catch (failure) {
            if (mounted.current && !controller.signal.aborted) {
              setError(failure instanceof Error ? failure.message : "가입 결과를 확인하지 못했어요.");
              setErrorStatus(failure instanceof FarmAuthError ? failure.status : null);
            }
          } finally {
            if (active.current === controller) active.current = null;
            if (mounted.current) setSubmitting(false);
          }
        }}
      >
        <div className="farm-signup-heading">
        <h2 id="farm-signup-title">회원가입</h2>
        <button
          type="button"
          className="farm-signup-autofill"
          disabled={submitting}
          onClick={(event) => {
            const form = event.currentTarget.form;
            if (!form) return;

            const suffix = String(crypto.getRandomValues(new Uint32Array(1))[0] % 1_000_000).padStart(6, "0");
            const values: Record<string, string> = {
              memberName: "김하루",
              identityFront: "000000",
              identityBack:
                (nationality === "내국인" ? "1" : "5") + suffix,
              memberId: "demo." + crypto.randomUUID().slice(0, 8),
              newPassword: "Demo1234!",
              confirmPassword: "Demo1234!",
            };

            Object.entries(values).forEach(([name, value]) => {
              const field = form.elements.namedItem(name) as HTMLInputElement;
              if (field) field.value = value;
            });

            setAutoFill(true);
            setVisibleStep(6);
          }}
        >
          체험 정보 자동 입력
        </button>
        </div>
        <fieldset className="farm-signup-fields" disabled={submitting}>

        <fieldset className="farm-signup-choice">
          <legend>이용 유형</legend>
          <div>
            {["근로자", "고용주"].map((value) => (
              <label key={value}>
                <input
                  type="radio"
                  name="memberRole"
                  value={value}
                  checked={value === memberRole}
                  onChange={() => setMemberRole(value)}
                  required
                />
                {value}
              </label>
            ))}
          </div>
        </fieldset>

        <fieldset className="farm-signup-choice">
          <legend>회원 구분</legend>
          <div>
            {(["내국인", "외국인"] as const).map((value) => (
              <label key={value}>
                <input
                  type="radio"
                  name="nationality"
                  value={value}
                  checked={nationality === value}
                  onChange={() => {
                    setNationality(value);
                    setError("");
                  }}
                />
                {value}
              </label>
            ))}
          </div>
        </fieldset>

        <label>
          이름
          <input
            name="memberName"
            autoComplete="name"
            maxLength={100}
            required
          />
        </label>

        <div className="farm-signup-reveal" hidden={visibleStep < 1}>
          <DemoSmsVerification
            autoFill={autoFill}
            onVerified={() =>
              setVisibleStep((value) => Math.max(value, 2))
            }
          />
        </div>

        <div className="farm-signup-reveal" hidden={visibleStep < 2}>
          <fieldset className="farm-signup-identity" key={nationality}>
            <legend>주민등록번호 / 외국인등록번호</legend>
            <div>
              <input
                name="identityFront"
                aria-label={`${identityLabel} 앞 6자리`}
                type="text"
                inputMode="numeric"
                autoComplete="off"
                pattern="[0-9]{6}"
                maxLength={6}
                placeholder="앞 6자리"
                required
              />
              <span aria-hidden="true">−</span>
              <input
                name="identityBack"
                aria-label={`${identityLabel} 뒤 7자리`}
                type="password"
                inputMode="numeric"
                autoComplete="off"
                pattern="[0-9]{7}"
                maxLength={7}
                placeholder="뒤 7자리"
                required
              />
            </div>
          </fieldset>
        </div>

        <div className="farm-signup-reveal" hidden={visibleStep < 3}>
          <label>
            아이디
            <input
              name="memberId"
              autoComplete="username"
              maxLength={100}
              placeholder="아이디는 최대 100자까지 입력할 수 있어요."
              required
            />
          </label>
        </div>

        <div className="farm-signup-reveal" hidden={visibleStep < 4}>
          <label>
            비밀번호
            <input
              name="newPassword"
              type="password"
              autoComplete="new-password"
              maxLength={72}
              placeholder="UTF-8 기준 최대 72바이트"
              required
            />
          </label>
        </div>

        <div className="farm-signup-reveal" hidden={visibleStep < 5}>
          <label>
            비밀번호 확인
            <input
              name="confirmPassword"
              type="password"
              autoComplete="new-password"
              maxLength={72}
              required
            />
          </label>
        </div>

        <div className="farm-signup-reveal" hidden={visibleStep < 6}>
        <label className="farm-signup-account-toggle">
          <input type="checkbox" name="includeSalaryAccount" checked={includeAccount} onChange={event => setIncludeAccount(event.currentTarget.checked)} />
          <span className="farm-signup-account-title">급여 수령 계좌도 함께 등록하기</span>
          <span className="farm-signup-account-optional">선택</span>
          <span className="farm-signup-account-reward">우리은행 계좌 등록하면 꿀머니 지급</span>
        </label>
        {includeAccount && <fieldset className="farm-signup-account">
          <legend>계좌 정보</legend>
          <label>은행<select name="bankCode" value={bank} required onChange={event => {
            const value = event.currentTarget.value;
            setBank(value);
            setAccountNumber(previous => formatSignupAccount(previous, value === "custom" ? customBank : value));
          }}>
            <option value="">은행을 선택하세요</option>
            {signupBanks.map(([code, label]) => <option key={code} value={code}>{label} ({code})</option>)}
            <option value="custom">기타 금융기관 · 코드 직접 입력</option>
          </select></label>
          {bank === "custom" && <label>은행 코드<input name="customBankCode" value={customBank} onChange={event => setCustomBank(event.currentTarget.value)} inputMode="numeric" pattern="[0-9]{3}" maxLength={3} placeholder="숫자 3자리" required /></label>}
          <label>계좌번호<input name="accountNumber" value={accountNumber} disabled={!bankReady} onChange={event => {
            const element = event.currentTarget;
            const raw = element.value;
            const caret = element.selectionStart ?? raw.length;
            const count = raw.slice(0, caret).replace(/-/g, "").length;
            const formatted = formatSignupAccount(raw, bankCode);
            setAccountNumber(formatted);
            if (formatted !== raw) requestAnimationFrame(() => {
              if (!element.isConnected || document.activeElement !== element) return;
              let end = 0, seen = 0;
              while (end < formatted.length && seen < count) { if (formatted[end] !== "-") seen++; end++; }
              element.setSelectionRange(end, end);
            });
          }} inputMode="numeric" maxLength={100} autoComplete="off" placeholder={bankReady ? "" : "은행을 먼저 선택하세요"} required /></label>
          <label>예금주명<input name="accountHolderName" autoComplete="off" maxLength={100} required value={accountHolder} onChange={event => setAccountHolder(event.target.value)} /></label>
          <DemoAccountVerification key={JSON.stringify([bankCode, accountNumber.replace(/-/g, ""), accountHolder])} ready={bankReady && /^[0-9]{1,30}$/.test(accountNumber.replace(/-/g, "")) && !!accountHolder.trim()} />
        </fieldset>}
        </div>

      {error && (
          <p className="farm-signup-error" role="alert">
            {errorStatus !== null ? "HTTP " + errorStatus + " · " : ""}{error}
          </p>
        )}

        <button
          type="submit"
          className="primary"
          disabled={
            submitting || visibleStep < 6
          }
        >
          {submitting ? "가입 처리 중…" : "회원가입 완료"}
        </button>

        <button
          type="button"
          className="text-button"
          disabled={submitting}
          onClick={onCancel}
        >
          로그인으로 돌아가기
        </button>
        </fieldset>
      </form>
    </section>
  );
}
