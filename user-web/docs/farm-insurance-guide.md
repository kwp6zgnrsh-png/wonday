# 지원 접수 후 보험 안내

실제 지원 접수 성공(201) 또는 동일 요청 결과 확인(200) 이후에만
`GET /api/farm/me/insurance-status`를 조회한다. 지원하기 버튼을 눌렀다는
이유만으로 지원 성공이나 보험 미가입을 가정하지 않는다.

| 조회 결과 | 표시 |
| --- | --- |
| `NOT_INSURED` | 기존 WONDAY 보험 배너 |
| `LINK_REQUIRED` | 같은 배너와 농업 계정 연결 상태 확인 안내 |
| `INSURED` | 배너 생략 |
| 조회 대기 | 접수 완료·보험 가입 상태 확인 중 안내 |
| 조회 실패 | 접수 성공은 유지하고 보험 가입 여부 확인 실패 안내. 미가입으로 바꾸지 않음 |

보험 계정이 없거나 농업 계정 연결이 확인되지 않으면 보험 서버는
`LINK_REQUIRED`를 반환한다. 이 결과는 가입 여부가 확인되지 않았다는
의미이며 `NOT_INSURED`로 변환하지 않는다. 배너의 상품 안내와 함께
연결 확인 설명을 제공한다. 기존 보험 앱 이동·내 지원 내역 이동·닫기
동작을 유지한다. 다른 앱의 보험 배너 및 영문 안내는 변경하지 않는다.

보험 조회 때문에 지원 POST를 추가 전송하지 않는다. 기존 회원·화면·공고
문맥 검증, 요청 취소 및 늦은 응답 무시 정책도 유지한다.

## 수정 후 검증

다음 회귀 코드를 보완하고 별도 검증자가 2026-12-07 모의 fetch·DOM 기반으로 재검증했다.

- 훅: 계정 미연결에서도 배너 표시, 닫기 후 재표시 방지, 계정 변경 및 늦은 응답 숨김.
- App: 실제 접수 성공 후 계정 미연결 응답을 지연시켜 배너·연결 안내 확인,
  접수 기록 보존, 중복 안내·추가 지원 POST·자동 재조회 없음 확인.
- App 테스트 준비에서 현재 화면이 호출하는 찜 건수·상태 조회도 명시적으로 모의.

영향 테스트 4파일 101건·user-web 전체 테스트 6,510건 통과, lint·build 성공이다.
영향 101건은 전체 6,510건에도 포함되므로 두 수치를 합산하지 않는다.
빌드에는 500kB 초과 chunk 경고가 남지만 실패는 아니다.
[최종 검증 요약](verification/2026-12-07-farm-application-insurance-banner/FINAL_SUMMARY.md)을 참고한다.
아래는 재현 명령이며 결과 확인 작업에서는 다시 실행하지 않았다.

```text
cd user-web
node --test tests/farm-insurance-status-api.test.mjs tests/farm-insurance-guide-hook.test.mjs tests/farm-insurance-guide-app.test.mjs tests/farm-app-history-app.test.mjs
npm test
npm run lint
npm run build
```

원래 `C:\Users\HCB\Desktop\wonday`에서 실행 중인 farm-api 통합 테스트,
다른 worktree, 운영·개발 DB, 실제 지원·보험 가입, 커밋·푸시는 이 작업 범위에서 제외한다.
