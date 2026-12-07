import { useEffect, useRef, useState } from 'react';
import type { FormEvent, ReactNode } from 'react';
import { useBankingSession } from './BankingSessionContext';
import { BankingApiError, openBankAccount } from './api/bankingApi';
import type { BankOpenedAccount } from './api/bankingApi';
import { accountOpeningTerms } from './accountOpeningTerms';
import { useFrontendSms } from './useFrontendSms';
import FrontendSmsNotification from './FrontendSmsNotification';
import { formatSignupPhone } from './signupFormatting';
import IdentityDocumentPreview from './IdentityDocumentPreview';
import Illustration from './Illustration';
import BankingModal from './BankingModal';

const steps = ['product', 'terms', 'phone', 'sms', 'profile', 'identity', 'password', 'review', 'complete'] as const;
type Step = typeof steps[number];
const labels = ['상품 안내', '약관 동의', '휴대폰 본인확인', '문자 인증', '고객정보 확인', '신분증 확인', '계좌 설정', '개설 내용 확인', '개설 완료'];
const jobs = ['농업 종사자', '근로자', '자영업자', '직장인', '학생', '기타'];
const purposes = ['급여 수령', '생활비 관리', '보험료 납부·보험금 수령', '사업 자금 관리', '기타'];

function Field({ label, children }: { label: string; children: ReactNode }) {
  return <label className="bank-opening-field"><span>{label}</span>{children}</label>;
}

export default function AccountOpeningFlow({ onClose }: {
  onClose: (account?: BankOpenedAccount, checkAccounts?: boolean) => void;
}) {
  const bank = useBankingSession();
  const customer = bank.customer;
  const sms = useFrontendSms();
  const [step, setStep] = useState<Step>('product');
  const [agreed, setAgreed] = useState<Record<string, boolean>>({});
  const [documentIndex, setDocumentIndex] = useState<number | null>(null);
  const [phone, setPhone] = useState(customer?.phone ?? '');
  const [carrier, setCarrier] = useState('');
  const [code, setCode] = useState('');
  const [verifiedPhone, setVerifiedPhone] = useState('');
  const [address, setAddress] = useState('');
  const [job, setJob] = useState('');
  const [purpose, setPurpose] = useState('');
  const [identityType, setIdentityType] = useState(customer?.nationalityType === 'FOREIGN' ? '외국인등록증' : '주민등록증');
  const [identityChecked, setIdentityChecked] = useState(false);
  const [pin, setPin] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [pinChecked, setPinChecked] = useState(false);
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [unknown, setUnknown] = useState(false);
  const [opened, setOpened] = useState<BankOpenedAccount | null>(null);
  const pending = useRef<AbortController | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const content = useRef<HTMLElement>(null);
  const agreedAll = accountOpeningTerms.every(term => agreed[term.id]);
  const index = steps.indexOf(step);
  useEffect(() => { heading.current?.focus(); content.current?.scrollTo(0, 0); }, [step]);
  useEffect(() => () => pending.current?.abort(), []);
  if (!customer) return null;

  function go(next: Step) {
    if (pending.current || unknown) return;
    if (step === 'sms') { sms.reset(); setCode(''); }
    setError(''); setStep(next);
  }
  const ready = agreedAll && verifiedPhone === phone && Boolean(address.trim() && job && purpose && identityChecked && pinChecked);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!customer || pending.current || unknown) return;
    if (step === 'product') return go('terms');
    if (step === 'terms') { if (agreedAll) go('phone'); return; }
    if (step === 'phone') {
      if (!carrier || !sms.request(phone)) return;
      setVerifiedPhone(''); setCode(''); go('sms'); return;
    }
    if (step === 'sms') {
      const result = sms.verify(code, phone);
      if (result === 'MATCH') { setVerifiedPhone(phone); go('profile'); }
      else setError(result === 'EXPIRED' ? '인증 시간이 지났어요. 재요청해 주세요.' : '인증번호가 일치하지 않아요. 다시 입력해 주세요.');
      return;
    }
    if (step === 'profile') { if (address.trim() && job && purpose) go('identity'); return; }
    if (step === 'identity') { if (identityChecked) go('password'); return; }
    if (step === 'password') {
      if (!/^\d{4}$/.test(pin) || pin !== confirmation) return;
      setPinChecked(true); setPin(''); setConfirmation(''); go('review'); return;
    }
    if (step !== 'review' || !ready) return;
    const controller = new AbortController(); pending.current = controller;
    setSubmitting(true); setError('');
    try {
      const result = await openBankAccount(controller.signal);
      if (controller.signal.aborted) return;
      setOpened(result); setAddress(''); setJob(''); setPurpose(''); setStep('complete');
    } catch (failure) {
      if (controller.signal.aborted) return;
      if (failure instanceof BankingApiError && failure.status === 401) { bank.expire(); return; }
      const definite = failure instanceof BankingApiError && failure.status !== null && [400, 403, 409].includes(failure.status);
      setUnknown(!definite);
      setError(definite ? '계좌를 개설하지 못했어요. 고객 상태와 입력 정보를 확인한 뒤 다시 요청해 주세요.' :
        '개설 결과를 확인하지 못했어요. 추가 요청 전에 계좌 목록을 확인해 주세요.');
    } finally {
      if (!controller.signal.aborted) { pending.current = null; setSubmitting(false); }
    }
  }

  let title = '', subtitle = '', body: ReactNode, button = '다음', disabled = false;
  switch (step) {
    case 'product':
      title = '일상의 금융을 하나의 통장으로'; subtitle = '원뱅킹 입출금통장'; button = '통장 개설하기';
      body = <><div className="bank-opening-product"><Illustration kind="won"/><strong>원뱅킹 입출금통장</strong><p>입금부터 이체까지, 필요한 금융을 간편하게</p></div>
        <dl className="bank-opening-summary"><div><dt>가입 대상</dt><dd>개인 고객</dd></div><div><dt>통화</dt><dd>원화 KRW</dd></div><div><dt>처음 잔액</dt><dd>0원</dd></div><div><dt>계좌번호</dt><dd>개설 시 자동 발급</dd></div></dl></>;
      break;
    case 'terms':
      title = '통장 개설을 위해 동의해 주세요'; subtitle = '상품과 계좌 이용에 필요한 내용을 확인해 주세요.'; button = '동의하고 계속하기'; disabled = !agreedAll;
      body = <div className="bank-opening-agreements"><button type="button" className={`bank-opening-all ${agreedAll ? 'checked' : ''}`} aria-pressed={agreedAll}
        onClick={() => setAgreed(Object.fromEntries(accountOpeningTerms.map(term => [term.id, !agreedAll])))}><span aria-hidden="true">✓</span> 필수 항목 전체 동의</button>
        {accountOpeningTerms.map((term, termIndex) => <div className="bank-opening-agreement" key={term.id}>
          <label><input type="checkbox" checked={Boolean(agreed[term.id])} onChange={event => setAgreed(value => ({ ...value, [term.id]: event.target.checked }))}/><span>[필수] {term.title}</span></label>
          <button type="button" aria-label={`${term.title} 자세히 보기`} onClick={() => setDocumentIndex(termIndex)}>›</button>
        </div>)}</div>;
      break;
    case 'phone':
      title = '휴대폰으로 본인을 확인할게요'; subtitle = `${customer.name}님의 휴대폰 번호를 확인해 주세요.`; button = '인증번호 받기'; disabled = !carrier || !/^\d{10,11}$/.test(phone);
      body = <><Illustration kind="message"/><Field label="통신사"><select aria-label="통신사" value={carrier} onChange={event => setCarrier(event.target.value)}><option value="">선택해 주세요</option>{['SKT', 'KT', 'LG U+', '알뜰폰'].map(value => <option key={value}>{value}</option>)}</select></Field>
        <Field label="휴대폰 번호"><input aria-label="휴대폰 번호" value={formatSignupPhone(phone)} inputMode="tel" maxLength={13} autoComplete="tel-national" placeholder="010-1234-5678"
          onChange={event => { setPhone(event.target.value.replace(/\D/g, '').slice(0, 11)); setVerifiedPhone(''); }}/></Field></>;
      break;
    case 'sms':
      title = '문자메시지로 받은 인증번호를 입력해 주세요'; subtitle = `${phone.slice(0, 3)}-****-${phone.slice(-4)}으로 인증번호를 보냈어요.`; button = '인증하기'; disabled = code.length !== 6;
      body = <><Field label="인증번호"><div className="with-trailing"><input aria-label="인증번호" value={code} maxLength={6} inputMode="numeric" autoComplete="one-time-code" placeholder="6자리 입력" onChange={event => setCode(event.target.value.replace(/\D/g, '').slice(0, 6))}/>
        <span className={sms.remaining === 0 ? 'expired' : ''}>{Math.floor(sms.remaining / 60)}:{String(sms.remaining % 60).padStart(2, '0')}</span>
        <button type="button" onClick={() => { if (!sms.extend()) setError('인증 시간이 지났어요. 재요청해 주세요.'); }}>시간연장</button></div></Field>
        <div className="align-right"><button type="button" className="text-button" onClick={() => { sms.request(phone); setCode(''); setError(''); }}>재요청하기</button></div></>;
      break;
    case 'profile':
      title = '고객정보를 확인해 주세요'; subtitle = '통장을 어떻게 사용하실지 알려 주세요.'; disabled = !address.trim() || !job || !purpose;
      body = <><Field label="이름"><input value={customer.name} readOnly/></Field><Field label="주소"><input aria-label="주소" value={address} maxLength={200} autoComplete="off" placeholder="주소를 입력해 주세요" onChange={event => setAddress(event.target.value)}/></Field>
        <Field label="직업"><select aria-label="직업" value={job} onChange={event => setJob(event.target.value)}><option value="">선택해 주세요</option>{jobs.map(value => <option key={value}>{value}</option>)}</select></Field>
        <Field label="거래목적"><select aria-label="거래목적" value={purpose} onChange={event => setPurpose(event.target.value)}><option value="">선택해 주세요</option>{purposes.map(value => <option key={value}>{value}</option>)}</select></Field></>;
      break;
    case 'identity':
      title = '신분증 정보를 확인해 주세요'; subtitle = '본인 명의의 신분증을 선택해 주세요.'; disabled = !identityChecked;
      body = <><Field label="신분증 종류"><select aria-label="신분증 종류" value={identityType} onChange={event => { setIdentityType(event.target.value); setIdentityChecked(false); }}>
        {(customer.nationalityType === 'FOREIGN' ? ['외국인등록증'] : ['주민등록증', '운전면허증', '모바일 신분증']).map(value => <option key={value}>{value}</option>)}</select></Field>
        <IdentityDocumentPreview name={customer.name} documentType={identityType}/>
        <label className="bank-opening-check"><input type="checkbox" checked={identityChecked} onChange={event => setIdentityChecked(event.target.checked)}/> 위 정보를 확인했어요</label></>;
      break;
    case 'password':
      title = '계좌 비밀번호를 입력해 주세요'; subtitle = '숫자 4자리를 한 번 더 입력해 확인해 주세요.'; disabled = !/^\d{4}$/.test(pin) || pin !== confirmation;
      body = <><Field label="계좌 비밀번호"><input aria-label="계좌 비밀번호" type="password" inputMode="numeric" autoComplete="new-password" maxLength={4} placeholder="숫자 4자리" value={pin} onChange={event => setPin(event.target.value.replace(/\D/g, '').slice(0, 4))}/></Field>
        <Field label="계좌 비밀번호 확인"><input aria-label="계좌 비밀번호 확인" type="password" inputMode="numeric" autoComplete="new-password" maxLength={4} placeholder="한 번 더 입력" value={confirmation} onChange={event => setConfirmation(event.target.value.replace(/\D/g, '').slice(0, 4))}/></Field>
        {confirmation && pin !== confirmation && <p className="error-message" role="alert">비밀번호가 일치하지 않아요.</p>}
        </>;
      break;
    case 'review':
      title = '개설 내용을 확인해 주세요'; subtitle = '아래 내용으로 입출금통장을 개설합니다.'; button = submitting ? '개설 중…' : '계좌 개설하기'; disabled = !ready || submitting || unknown;
      body = <dl className="bank-opening-summary"><div><dt>상품</dt><dd>원뱅킹 입출금통장</dd></div><div><dt>예금주</dt><dd>{customer.name}</dd></div><div><dt>주소</dt><dd>{address}</dd></div><div><dt>직업</dt><dd>{job}</dd></div><div><dt>거래목적</dt><dd>{purpose}</dd></div><div><dt>최초 잔액</dt><dd>0원</dd></div></dl>;
      break;
    case 'complete':
      title = '통장 개설이 완료되었어요'; subtitle = `${customer.name}님의 새로운 금융생활을 응원해요.`; button = '내 계좌 보기';
      body = <><Illustration kind="success"/>{opened && <div className="bank-opening-result"><span>원뱅킹 입출금통장</span><strong>{opened.accountNumber}</strong><p>{opened.balance.toLocaleString('ko-KR')}원 · {opened.currency}</p></div>}</>;
      break;
  }
  const document = documentIndex === null ? null : accountOpeningTerms[documentIndex];
  return <section className={`bank-account-opening screen-${step}`} aria-label="입출금통장 계좌 개설">
    <div className="bank-opening-page" inert={Boolean(document)}>
      <header className="bank-opening-header"><button type="button" aria-label="이전 화면" disabled={submitting || unknown || step === 'complete'} onClick={() => index === 0 ? onClose() : go(steps[index - 1])}>‹</button><span>{labels[index]}</span>
        <button type="button" aria-label="계좌 개설 닫기" disabled={submitting} onClick={() => onClose(opened ?? undefined, unknown)}>×</button></header>
      <div className="bank-opening-progress" role="progressbar" aria-label="계좌 개설 진행률" aria-valuemin={0} aria-valuemax={steps.length - 1} aria-valuenow={index}><span style={{ width: `${index / (steps.length - 1) * 100}%` }}/></div>
      <form className="bank-opening-form" aria-busy={submitting} onSubmit={event => step === 'complete' ? (event.preventDefault(), onClose(opened ?? undefined)) : void submit(event)}>
        <main ref={content} className="bank-opening-content"><div className="page-title"><h1 ref={heading} tabIndex={-1}>{title}</h1><p>{subtitle}</p></div>{body}
          {error && <p className="error-message" role="alert">{error}</p>}</main>
        <footer className="bank-opening-footer">{unknown ? <button className="primary" type="button" onClick={() => onClose(undefined, true)}>계좌 목록 확인하기</button> : <button className="primary" type="submit" disabled={disabled}>{button}</button>}</footer>
      </form>
    </div>
    {step === 'sms' && sms.noticeOpen && sms.challenge && <FrontendSmsNotification challenge={sms.challenge} closing={sms.noticeClosing} onClose={sms.dismiss}/>}
    {document && <div className="bank-opening-terms-overlay"><BankingModal className="bank-opening-terms-dialog" label={document.title} onClose={() => setDocumentIndex(null)}>
      <header><h2>{document.title}</h2><button type="button" aria-label="약관 닫기" onClick={() => setDocumentIndex(null)}>×</button></header>
      <div className="bank-opening-terms-body">{document.sections.map(([heading, text]) => <section key={heading}><h3>{heading}</h3><p>{text}</p></section>)}</div>
      <button type="button" className="primary" onClick={() => setDocumentIndex(null)}>확인</button>
    </BankingModal></div>}
  </section>;
}
