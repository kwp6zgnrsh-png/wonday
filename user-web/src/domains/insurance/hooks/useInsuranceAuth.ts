import { useCallback, useEffect, useRef, useState } from "react";
import { getInsuranceMe, loginInsurance, logoutInsurance, signupInsurance } from "../api/insuranceAuthApi";
import type { InsuranceSessionMember, InsuranceSignupRequest } from "../api/insuranceAuthApi";

export type InsuranceAuthOperation = "restore" | "login" | "logout" | "signup" | null;
type InsuranceAuthState = {
  status: "checking" | "anonymous" | "authenticated" | "error";
  member: InsuranceSessionMember | null;
  operation: InsuranceAuthOperation;
  error: string | null;
};
const initialState: InsuranceAuthState = { status: "checking", member: null, operation: "restore", error: null };
const anonymous: InsuranceAuthState = { status: "anonymous", member: null, operation: null, error: null };
const signedIn = (member: InsuranceSessionMember): InsuranceAuthState =>
  ({ status: "authenticated", member, operation: null, error: null });
const message = (error: unknown) => error instanceof Error ? error.message : "로그인 상태를 확인하지 못했어요.";

export function useInsuranceAuth(onAuthenticated?: (member: InsuranceSessionMember) => void) {
  const [state, setState] = useState<InsuranceAuthState>(initialState);
  const sequence = useRef(0);
  const pending = useRef<AbortController | null>(null);
  const operation = useRef<InsuranceAuthOperation>("restore");
  const mounted = useRef(false);
  // 최초 복원·재확인·로그인이 같은 완료 경로를 쓰고, 화면 콜백은 최신 문맥을 읽는다.
  const authenticated = useRef(onAuthenticated);
  useEffect(() => { authenticated.current = onAuthenticated; }, [onAuthenticated]);

  useEffect(() => {
    mounted.current = true;
    const version = ++sequence.current;
    const controller = new AbortController();
    pending.current = controller;
    operation.current = "restore";
    void getInsuranceMe(controller.signal).then(member => {
      if (mounted.current && sequence.current === version) {
        setState(member ? signedIn(member) : anonymous);
        if (member) authenticated.current?.(member);
      }
    }).catch(error => {
      if (mounted.current && sequence.current === version && !controller.signal.aborted) {
        setState({ status: "error", member: null, operation: null, error: message(error) });
      }
    }).finally(() => {
      if (sequence.current === version) { operation.current = null; pending.current = null; }
    });
    return () => {
      mounted.current = false;
      pending.current?.abort();
      pending.current = null;
      operation.current = null;
    };
  }, []);

  function begin(next: InsuranceAuthOperation) {
    if (!mounted.current || operation.current !== null) return null;
    pending.current?.abort();
    const controller = new AbortController();
    const version = ++sequence.current;
    operation.current = next;
    pending.current = controller;
    return { controller, version };
  }
  function current(version: number) { return mounted.current && sequence.current === version; }
  function finish(version: number) {
    if (sequence.current === version) { operation.current = null; pending.current = null; }
  }

  async function refresh(): Promise<void> {
    const task = begin("restore");
    if (!task) return;
    setState(initialState);
    try {
      const member = await getInsuranceMe(task.controller.signal);
      if (current(task.version)) {
        setState(member ? signedIn(member) : anonymous);
        if (member) authenticated.current?.(member);
      }
    } catch (error) {
      if (current(task.version)) setState({ status: "error", member: null, operation: null, error: message(error) });
    } finally { finish(task.version); }
  }

  async function login(loginId: string, password: string): Promise<InsuranceSessionMember | null> {
    const task = begin("login");
    if (!task) return null;
    setState({ status: "anonymous", member: null, operation: "login", error: null });
    try {
      const member = await loginInsurance(loginId, password, task.controller.signal);
      if (!current(task.version)) return null;
      setState(signedIn(member));
      authenticated.current?.(member);
      return member;
    } catch (error) {
      if (current(task.version)) setState({ status: "anonymous", member: null, operation: null, error: message(error) });
      return null;
    } finally { finish(task.version); }
  }

  async function logout(): Promise<boolean> {
    const task = begin("logout");
    if (!task) return false;
    setState(previous => ({ ...previous, operation: "logout", error: null }));
    try {
      await logoutInsurance(task.controller.signal);
      if (!current(task.version)) return false;
      setState(anonymous);
      return true;
    } catch (error) {
      // 서버 종료를 확인하지 못한 상태에서 화면만 로그아웃시키지 않는다.
      if (current(task.version)) setState(previous => ({ ...previous, operation: null, error: message(error) }));
      return false;
    } finally { finish(task.version); }
  }

  async function signup(input: InsuranceSignupRequest): Promise<boolean> {
    const task = begin("signup");
    if (!task) return false;
    setState(previous => ({ ...previous, operation: "signup", error: null }));
    try {
      await signupInsurance(input, task.controller.signal);
      if (!current(task.version)) return false;
      setState(anonymous);
      return true;
    } catch (error) {
      if (current(task.version)) setState(previous => ({ ...previous, operation: null, error: message(error) }));
      return false;
    } finally { finish(task.version); }
  }

  // 보호 API에서 권한 상실이 확인되면 진행 중인 인증과 기존 회원 문맥을 폐기한다.
  const expireSession = useCallback(() => {
    if (!mounted.current) return;
    ++sequence.current;
    pending.current?.abort();
    pending.current = null;
    operation.current = null;
    setState(anonymous);
  }, []);

  return { ...state, login, logout, refresh, signup, expireSession };
}

export type InsuranceAuthController = ReturnType<typeof useInsuranceAuth>;
