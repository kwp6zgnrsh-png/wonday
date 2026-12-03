import { useEffect, useRef, useState } from "react";
import { getFarmMe, loginFarm, logoutFarm } from "../api/farmAuthApi";
import type { FarmSessionMember } from "../api/farmAuthApi";

export type FarmAuthOperation = "restore" | "login" | "logout" | null;
type FarmAuthState = {
  status: "checking" | "anonymous" | "authenticated" | "error";
  member: FarmSessionMember | null;
  operation: FarmAuthOperation;
  error: string | null;
};
const initialState: FarmAuthState = { status: "checking", member: null, operation: "restore", error: null };
const anonymous: FarmAuthState = { status: "anonymous", member: null, operation: null, error: null };
const signedIn = (member: FarmSessionMember): FarmAuthState =>
  ({ status: "authenticated", member, operation: null, error: null });
const message = (error: unknown) => error instanceof Error ? error.message : "로그인 상태를 확인하지 못했어요.";

export function useFarmAuth() {
  const [state, setState] = useState<FarmAuthState>(initialState);
  const sequence = useRef(0);
  const pending = useRef<AbortController | null>(null);
  const operation = useRef<FarmAuthOperation>("restore");
  const mounted = useRef(false);

  useEffect(() => {
    mounted.current = true;
    const version = ++sequence.current;
    const controller = new AbortController();
    pending.current = controller;
    operation.current = "restore";
    void getFarmMe(controller.signal).then(member => {
      if (mounted.current && sequence.current === version) setState(member ? signedIn(member) : anonymous);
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

  function begin(next: FarmAuthOperation) {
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
      const member = await getFarmMe(task.controller.signal);
      if (current(task.version)) setState(member ? signedIn(member) : anonymous);
    } catch (error) {
      if (current(task.version)) setState({ status: "error", member: null, operation: null, error: message(error) });
    } finally { finish(task.version); }
  }

  async function login(loginId: string, password: string): Promise<FarmSessionMember | null> {
    const task = begin("login");
    if (!task) return null;
    setState({ status: "anonymous", member: null, operation: "login", error: null });
    try {
      const member = await loginFarm(loginId, password, task.controller.signal);
      if (!current(task.version)) return null;
      setState(signedIn(member));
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
      await logoutFarm(task.controller.signal);
      if (!current(task.version)) return false;
      setState(anonymous);
      return true;
    } catch (error) {
      // 서버 종료를 확인하지 못한 상태에서 화면만 로그아웃시키지 않는다.
      if (current(task.version)) setState(previous => ({ ...previous, operation: null, error: message(error) }));
      return false;
    } finally { finish(task.version); }
  }

  return { ...state, login, logout, refresh };
}

export type FarmAuthController = ReturnType<typeof useFarmAuth>;
