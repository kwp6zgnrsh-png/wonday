export const platformDraftVersion = "farm-platform-v4-draft";
export type PlatformConsentDraft = { version: string; enabled: boolean; items: Record<string, boolean> };
export function requiredDraftChoices(foreign: boolean) { return ["1-0", "2-0", "3-0", ...(foreign ? ["4-0", "4-1"] : [])]; }
export function readPlatformDraft(form: HTMLFormElement, foreign: boolean): PlatformConsentDraft | undefined {
  const raw = new FormData(form).get("platformConsentDraft");
  if (!raw) return;
  const draft = JSON.parse(String(raw)) as PlatformConsentDraft;
  if (!draft.enabled) return;
  if (draft.version !== platformDraftVersion || requiredDraftChoices(foreign).some(key => draft.items[key] !== true))
    throw new Error("약관을 열어 필수 항목에 동의한 뒤 동의하기를 눌러 주세요.");
  return draft;
}
