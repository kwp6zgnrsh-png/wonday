import DemoSmsVerification from "./DemoSmsVerification";
import { SalaryAccountFields } from "./FarmSalaryAccountCard";
import { readSalaryAccount } from "./farmSalaryAccount";
import { useState } from "react";
import { hashFarmPassword, identityNumberError } from "./farmRegistration";
import type { FarmMember, FarmNationality } from "./farmRegistration";

export default function FarmSignup({
  initialRole,
  members,
  onRegister,
  onCancel,
  submissionDisabledMessage,
}: {
  initialRole: string;
  members: readonly FarmMember[];
  onRegister: (member: FarmMember) => void;
  onCancel: () => void;
  submissionDisabledMessage?: string;
}) {
  const [memberRole, setMemberRole] = useState(initialRole);
  const [nationality, setNationality] = useState<FarmNationality>("내국인");
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [autoFill, setAutoFill] = useState(false);
  const [visibleStep, setVisibleStep] = useState(0);

  const identityLabel =
    nationality === "내국인" ? "주민등록번호" : "외국인등록번호";

  return (
    <section className="farm-signup" aria-labelledby="farm-signup-title">
      <h2 id="farm-signup-title">회원가입</h2>
      <p>회원 구분과 가입 정보를 입력해 주세요.</p>

      {submissionDisabledMessage && (
        <p className="farm-auth-error" role="status">
          {submissionDisabledMessage}
        </p>
      )}

      <form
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
          if (submitting || submissionDisabledMessage) return;

          const form = event.currentTarget;
          const data = new FormData(form);

          if (data.get("smsVerified") !== "verified") {
            return setError("전화번호 인증을 완료해 주세요.");
          }

          const id = String(data.get("memberId") ?? "").trim();
          const password = String(data.get("newPassword") ?? "");
          const name = String(data.get("memberName") ?? "").trim();
          const phone = String(data.get("memberPhone") ?? "").replace(/\D/g, "");

          if (!/^01[016789]\d{7,8}$/.test(phone)) {
            return setError("전화번호를 확인해 주세요.");
          }

          const identityError = identityNumberError(
            String(data.get("identityFront") ?? ""),
            String(data.get("identityBack") ?? ""),
            nationality,
          );

          if (!name) return setError("이름을 입력해 주세요.");

          if (
            members.some(
              (member) => member.id.toLowerCase() === id.toLowerCase(),
            ) ||
            ["worker.demo", "farmer.demo"].includes(id.toLowerCase())
          ) {
            return setError("이미 사용 중인 아이디예요.");
          }

          if (password !== data.get("confirmPassword")) {
            return setError("비밀번호가 일치하지 않아요.");
          }
          if (identityError) return setError(identityError);

          const salary = readSalaryAccount(data, true);
          if (salary.error) return setError(salary.error);

          setError("");
          setSubmitting(true);

          try {
            const salt = crypto.randomUUID();
            const passwordHash = await hashFarmPassword(password, salt);

            onRegister({
              id,
              name,
              phone,
              role:
                data.get("memberRole") === "고용주" ? "고용주" : "근로자",
              nationality,
              salt,
              passwordHash,
              ...(salary.account ? { salaryAccount: salary.account } : {}),
            });

            form.reset();
          } catch {
            setError("가입 정보를 저장하지 못했어요. 다시 시도해 주세요.");
          } finally {
            setSubmitting(false);
          }
        }}
      >
        <button
          type="button"
          className="secondary"
          onClick={(event) => {
            const form = event.currentTarget.form;
            if (!form) return;

            const values: Record<string, string> = {
              memberName: "김하루",
              identityFront: "950101",
              identityBack:
                nationality === "내국인" ? "1234567" : "5234567",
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
            maxLength={60}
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
            <legend>{identityLabel}</legend>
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
              minLength={4}
              maxLength={20}
              pattern="[A-Za-z0-9._-]{4,20}"
              aria-describedby="farm-signup-id-help"
              required
            />
          </label>
          <p id="farm-signup-id-help" className="farm-signup-help">
            영문·숫자·점·밑줄·하이픈 4~20자
          </p>
        </div>

        <div className="farm-signup-reveal" hidden={visibleStep < 4}>
          <label>
            비밀번호
            <input
              name="newPassword"
              type="password"
              autoComplete="new-password"
              minLength={8}
              maxLength={64}
              placeholder="8자 이상"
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
              minLength={8}
              maxLength={64}
              required
            />
          </label>
        </div>

        <div className="farm-signup-reveal" hidden={visibleStep < 6}>
          <SalaryAccountFields employer={memberRole === "고용주"} />
          <p className="farm-signup-help">
            체험용 가입이에요. 실제 등록번호를 입력하지 마세요.
            입력한 등록번호는 저장하지 않아요.
          </p>
        </div>

        {error && (
          <p className="farm-signup-error" role="alert">
            {error}
          </p>
        )}

        <button
          type="submit"
          className="primary"
          disabled={
            submitting || !!submissionDisabledMessage || visibleStep < 6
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
      </form>
    </section>
  );
}