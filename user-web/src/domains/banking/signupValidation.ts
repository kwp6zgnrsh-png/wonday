export type BankSignupIdentity = Readonly<{
  name: string; phone: string; nationalityType: 'DOMESTIC' | 'FOREIGN'; identityNumber: string;
}>;
export type BankSignupRequest = BankSignupIdentity & Readonly<{ loginId: string; password: string }>;

// SignupRequest와 CustomerSignupService의 계약. DB 컬럼 길이보다 DTO의 가입 제한을 우선한다.
export function signupCredentialErrors(loginId: string, password: string, confirmation: string) {
  return {
    loginId: /^[A-Za-z0-9._-]{4,12}$/.test(loginId) ? '' : '아이디는 영문·숫자·마침표(.)·밑줄(_)·하이픈(-)으로 4~12자 입력해 주세요.',
    password: !password.trim() || password.length < 8 || password.length > 72 ? '비밀번호는 8~72자로 입력해 주세요.' :
      new TextEncoder().encode(password).length > 72 ? '비밀번호가 너무 길어요. 입력한 글자 수를 줄여 주세요.' : '',
    confirmation: !confirmation ? '비밀번호를 한 번 더 입력해 주세요.' : password !== confirmation ? '비밀번호가 일치하지 않아요.' : '',
  };
}

export function validSignupIdentity(identity: BankSignupIdentity): boolean {
  return Boolean(identity.name.trim()) && identity.name.length <= 100 && /^[0-9]{10,11}$/.test(identity.phone) &&
    ['DOMESTIC', 'FOREIGN'].includes(identity.nationalityType) && /^[0-9]{13}$/.test(identity.identityNumber);
}
