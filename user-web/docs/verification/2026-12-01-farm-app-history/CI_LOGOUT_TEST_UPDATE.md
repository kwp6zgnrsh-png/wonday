# APP-04 병합 전 보험 로그아웃 테스트 준비 단계 보완

- 작성일: 2026-12-01
- 작업 폴더: C:\Users\HCB\Desktop\wonday
- 최초 수정 위치: C:\Users\HCB\.codex\worktrees\farm-history\wonday
- 브랜치: codex/farm-history
- 기준 HEAD: f4f22b0
- 수정 파일: user-web/tests/insurance-auth-app.test.mjs

## 원인과 변경

기존 테스트는 localStorage의 근무 자료와 농업 취소 모달을 사용했다. APP-04의 내 근무 화면은 서버 조회 전용이며 취소 연결은 후속 범위이므로 해당 버튼이 없다. 전달받은 CI 실패 설명은 소스와 일치하며 이번 작업에서 CI 로그나 테스트를 실행해 재현한 것은 아니다.

준비 단계를 현재 농업 MY의 이력서·경력 화면으로 바꿨다. 농업 세션·공고 목록·APP-04 건수와 목록은 모의 응답으로 제공한다. 지원·근무 자료를 localStorage에 삽입하지 않는다.

보험 로그아웃을 응답 대기로 둔 뒤 농업 화면에 미제출 자기소개·경험을 입력한다. 늦은 보험 204 응답 뒤 같은 화면·입력창·입력값 유지, 자동 저장 없음, 농업 로그인 유지, 농업 쓰기 요청 없음, 보험 로그아웃 1회와 보험 MY의 로그인 화면을 검사한다. 기존 별도 모달 유지 테스트는 그대로 보존했다.

## 재검증 범위와 상태

user-web에서 아래 파일만 단위 테스트로 재검증한다.

~~~powershell
node --test tests/insurance-auth-app.test.mjs
~~~

현재 상태: 독립 재검증에서 insurance-auth-app.test.mjs 22개 모두 통과했다. 실패·취소·제외 0, 종료 코드 0이며 확인 담당이 보고서와 원본 로그를 대조했다. 테스트 파일·운영 코드는 검증 과정에서 수정되지 않았다.

검증 기록: [INSURANCE_LOGOUT_RECHECK_REPORT.md](insurance-logout-recheck/INSURANCE_LOGOUT_RECHECK_REPORT.md). 이번 22개는 기존 APP-04 결과와 급여 계좌 522개와 별개이며 합산하지 않는다. 로컬 모의 HTTP·jsdom 단위 테스트 결과로, PR #64 CI 재실행이나 실제 서버·DB 검증 결과를 의미하지 않는다. 확인 담당은 테스트를 재실행하지 않았다.
운영 코드는 수정하지 않았다. 급여 계좌 커밋 6c41cfc와 보고서를 보존한 뒤 수정 파일을 원래 wonday의 codex/farm-history로 옮겼다. 기존 APP-04·급여 계좌 보고서 22개는 SHA-256 일치를 확인해 보존했다. 의존성 설치·서버·DB·통합 테스트·커밋·푸시는 수행하지 않았다.
