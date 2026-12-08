import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, viteServer } from './farm-login-support.mjs';

installDom();
const React = await import('react');
const { createRoot } = await import('react-dom/client');
const vite = await viteServer();
after(() => vite.close());
const { default: IdentityNumberInput } = await vite.ssrLoadModule('/src/domains/banking/IdentityNumberInput.tsx');

test('직전 입력의 React 반영 전에 선택한 마스킹 자리를 유지하고 해당 원문만 교체한다', async () => {
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  let submittedValue;
  function Form() {
    const [value, setValue] = React.useState('9501011234567');
    submittedValue = value;
    return React.createElement(IdentityNumberInput, { value, onValueChange: setValue });
  }
  const edit = (input, inputType, data = null) => input.dispatchEvent(new window.InputEvent('beforeinput', {
    bubbles: true, cancelable: true, inputType, data,
  }));
  try {
    await React.act(async () => root.render(React.createElement(Form)));
    const input = host.querySelector('input');
    input.focus();
    input.setSelectionRange(14, 14);
    await React.act(async () => edit(input, 'deleteContentBackward'));
    assert.equal(input.value, '950101-1*****');
    await React.act(async () => {
      edit(input, 'insertText', '7');
      assert.equal(input.value, '950101-1******');
      // 브라우저는 마스킹 값을 이미 표시하지만 React의 직전 입력 커밋은 아직 대기 중이다.
      input.setSelectionRange(8, 9);
    });
    assert.deepEqual([input.selectionStart, input.selectionEnd], [8, 9]);
    await React.act(async () => edit(input, 'insertText', '9'));
    assert.equal(input.value, '950101-1******');
    assert.equal(submittedValue, '9501011934567');
    assert.deepEqual([input.selectionStart, input.selectionEnd], [9, 9]);
  } finally {
    await React.act(async () => root.unmount());
    host.remove();
  }
});
