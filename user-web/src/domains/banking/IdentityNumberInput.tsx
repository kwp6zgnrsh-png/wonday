import { useEffect, useLayoutEffect, useRef } from 'react';

import { formatIdentityNumber } from './signupFormatting';

const rawPosition = (position: number) => position <= 6 ? position : position - 1;
const displayPosition = (position: number) => position < 6 ? position : position + 1;

export default function IdentityNumberInput({ value, onValueChange }: {
  value: string; onValueChange: (value: string) => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  const latest = useRef({ value, onValueChange });
  const caret = useRef<number | null>(null);
  const fallbackEdit = useRef<(() => void) | null>(null);
  useLayoutEffect(() => {
    latest.current = { value, onValueChange };
    if (caret.current !== null && input.current) {
      input.current.setSelectionRange(caret.current, caret.current);
      caret.current = null;
    }
  });
  useEffect(() => {
    const element = input.current!;
    function replace(text: string, backwards = false, forwards = false, selection?: { start: number; end: number }) {
      const current = latest.current;
      let start = rawPosition(selection?.start ?? element.selectionStart ?? 0);
      let end = rawPosition(selection?.end ?? element.selectionEnd ?? 0);
      if (start === end) {
        if (backwards) start = Math.max(0, start - 1);
        if (forwards) end = Math.min(current.value.length, end + 1);
      }
      const digits = text.replace(/\D/g, '');
      if (text && !digits) return;
      const inserted = digits.slice(0, Math.max(0, 13 - (current.value.length - (end - start))));
      const next = current.value.slice(0, start) + inserted + current.value.slice(end);
      if (next === current.value) return;
      caret.current = displayPosition(start + inserted.length);
      latest.current = { ...current, value: next };
      // beforeinput을 취소했으므로 DOM 값과 커서를 함께 반영한 뒤 React 상태와 맞춘다.
      element.value = formatIdentityNumber(next);
      element.setSelectionRange(caret.current, caret.current);
      current.onValueChange(next);
    }
    const beforeInput = (event: InputEvent) => {
      fallbackEdit.current = null;
      // 일부 모바일 키보드의 취소할 수 없는 입력도 수정 전 선택 영역으로 복구한다.
      if (!event.cancelable) {
        const selection = { start: element.selectionStart ?? 0, end: element.selectionEnd ?? 0 };
        if (event.inputType.startsWith('delete')) {
          fallbackEdit.current = () => replace('', event.inputType.endsWith('Backward'), event.inputType.endsWith('Forward'), selection);
        } else if (event.inputType.startsWith('insert') && event.data !== null) {
          fallbackEdit.current = () => replace(event.data!, false, false, selection);
        }
        return;
      }
      if (event.inputType.startsWith('delete')) {
        event.preventDefault();
        replace('', event.inputType.endsWith('Backward'), event.inputType.endsWith('Forward'));
      } else if (event.inputType.startsWith('insert') && event.data !== null) {
        event.preventDefault(); replace(event.data);
      }
    };
    const paste = (event: ClipboardEvent) => {
      event.preventDefault(); replace(event.clipboardData?.getData('text') ?? '');
    };
    element.addEventListener('beforeinput', beforeInput);
    element.addEventListener('paste', paste);
    return () => {
      element.removeEventListener('beforeinput', beforeInput);
      element.removeEventListener('paste', paste);
    };
  }, []);
  return <input ref={input} name="identityNumber" value={formatIdentityNumber(value)}
    onChange={event => {
      if (fallbackEdit.current) {
        const edit = fallbackEdit.current; fallbackEdit.current = null; edit(); return;
      }
      // 자동 채우기처럼 전체 숫자를 전달하는 입력도 원문 숫자로 정규화한다.
      const text = event.target.value;
      if (!text.includes('*')) onValueChange(text.replace(/\D/g, '').slice(0, 13));
    }} maxLength={14} autoComplete="off" inputMode="numeric" spellCheck={false} placeholder="000000-0******"/>;
}
