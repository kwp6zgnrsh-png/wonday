import { useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import '../styles/InsuranceIdentityMismatchDialog.css';
export default function InsuranceIdentityMismatchDialog({ host, onClose }: { host: HTMLElement; onClose: () => void }) {
  const dialog = useRef<HTMLDivElement>(null);
  useEffect(() => { dialog.current?.focus(); }, []);
  return createPortal(<div className="insurance-identity-mismatch-shade"><div className="insurance-identity-mismatch-dialog" ref={dialog} tabIndex={-1} role="alertdialog" aria-modal="true" aria-labelledby="insurance-identity-mismatch-title" aria-describedby="insurance-identity-mismatch-description" onKeyDown={event => {
    if (event.key === 'Escape') { event.stopPropagation(); event.preventDefault(); onClose(); }
    if (event.key === 'Tab') { event.preventDefault(); dialog.current?.querySelector('button')?.focus(); }
  }}>
    <span className="insurance-identity-mismatch-mark" aria-hidden="true">!</span>
    <h3 id="insurance-identity-mismatch-title">인증정보가 다릅니다.</h3>
    <p id="insurance-identity-mismatch-description">도농인력중개플랫폼에 등록된 이름, 내·외국인 구분, 휴대폰번호와 식별번호가 일치하는지 확인해 주세요.</p>
    <p className="insurance-identity-mismatch-note">회원가입과 계정 연결은 완료되지 않았어요.</p>
    <button type="button" onClick={onClose}>정보 다시 확인</button>
  </div></div>, host);
}
