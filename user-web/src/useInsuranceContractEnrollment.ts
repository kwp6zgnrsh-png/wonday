import { useEffect, useRef, useState } from "react";
import { enrollInsuranceContract, InsuranceContractError } from "./insuranceContractApi";
import type { ContractEnrollmentInput } from "./insuranceContractApi";

export function useInsuranceContractEnrollment() {
  const [state, setState] = useState<{ busy: boolean; error: InsuranceContractError | null }>({ busy: false, error: null });
  const active = useRef(false); const pending = useRef<AbortController | null>(null); const blocked = useRef(false);
  useEffect(() => { active.current = true; return () => { active.current = false; pending.current?.abort(); }; }, []);
  async function submit(input: ContractEnrollmentInput) {
    // 결과가 불명확하거나 409인 요청은 새 POST로 자동 재시도하지 않는다.
    if (!active.current || blocked.current || pending.current) return null;
    const controller = new AbortController(); pending.current = controller; setState({ busy: true, error: null });
    try {
      const contract = await enrollInsuranceContract(input, controller.signal);
      if (!active.current || controller.signal.aborted) return null;
      blocked.current = true; setState({ busy: false, error: null }); return contract;
    } catch (error) {
      if (active.current && !controller.signal.aborted) {
        const failure = error instanceof InsuranceContractError ? error : new InsuranceContractError("가입 결과를 확인하지 못했어요. 내 계약을 확인해 주세요.", null, null, true);
        blocked.current = failure.outcomeUnknown || failure.status === 409;
        setState({ busy: false, error: failure });
      }
      return null;
    } finally { if (pending.current === controller) pending.current = null; }
  }
  return { ...state, submit };
}
