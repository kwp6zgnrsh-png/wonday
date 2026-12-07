# 뱅킹 화면 관리 위치

`WooriBankingApp.tsx`가 `BankingScreen.tsx`를 직접 렌더링합니다. iframe이나 별도 HTML 페이지를 사용하지 않습니다.

- `runtime.js`: 국내·글로벌 가입 체험, 로그인, 홈·메뉴 화면을 연결합니다. 기존 배포 화면에서 가져온 JSX 런타임 호출 형태의 코드가 남아 있으며 `user-web`의 React·ReactDOM을 공유합니다.
- `TransferHistory.tsx`, `TransactionFilters.tsx`, `BankingModal.tsx`: 거래 내역·검색·조회 조건과 모달의 초점 처리를 담당합니다.
- `transferLedger.ts`, `transactionConditions.ts`, `unavailableBankingActions.ts`: 체험 거래 데이터·조회 조건·미구현 동작 안내를 관리합니다. 홈 잔액과 거래 내역은 같은 거래 데이터를 사용합니다.
- `Bank*Icon.tsx`, `RecommendServiceIcon.tsx`, `BankMenuArtwork.tsx`, `Illustration.tsx`, `WonLoginSplash.tsx`: 아이콘·일러스트·로그인 로딩 화면입니다.
- `bankingMenuGroups.ts`: 국내 서비스 메뉴 목록입니다. 통합 화면에서 사용하던 상품·금융업무지원 아이콘 구분을 유지합니다.
- `honey-pick.js`, `global-jobs.js`: 꿀머니와 일자리 화면.
- `banking.css`, `TransferHistory.css`, `honey-pick.css`, `global-jobs.css`: Shadow DOM 안에 주입하는 화면 스타일입니다. 거래 내역 스타일도 외부 농업·보험 화면으로 퍼지지 않습니다. `WooriBanking.css`는 바깥 앱 컨테이너 스타일입니다.
- 이미지·폰트: 같은 디렉터리에서 Vite가 함께 빌드합니다. 공통 우리금융 심벌은 `src/shared/assets/woori-financial-symbol.ico`를 사용합니다.
- `BankingScreen.tsx`: 같은 페이지의 Shadow DOM에 직접 마운트하여 스타일을 격리합니다. 화면 전용 URL 상태를 사용하고 보험·급여계좌·납부 동작은 전달받은 콜백을 호출합니다. 화면 종료 시 루트·이벤트·타이머를 해제합니다.

반응형 스타일은 외부 브라우저 폭 대신 화면 컨테이너 크기를 기준으로 동작합니다. 기존 실행 파일에만 있던 수정 사항을 보존했으므로, 향후 화면 코드는 이 디렉터리에서 수정합니다.

세 위치를 비교한 통합 기준은 다음과 같습니다.

| 비교 대상 | 반영 방식 |
| --- | --- |
| 기존 루트 `won-banking-web` | 공통 아이콘·일러스트·메뉴 데이터의 원본을 반영했습니다. 국내 가입 체험·홈·메뉴, 글로벌 가입·홈 기능은 기존 통합 런타임과 대조한 뒤 독립 앱을 제거했습니다. |
| 기존 `user-web/vendor/won-banking-web` | 사용 중이던 11개 파일을 이 디렉터리로 옮기고 이미지·코드·테스트 import를 수정했습니다. vendor 폴더는 제거했습니다. |
| 기존 `domains/banking` | 꿀머니, 다국어·지역별 일자리, 보험·급여계좌·보험료·농업 화면 이동, Shadow DOM과 종료 처리를 유지했습니다. 런타임에 중복으로 들어 있던 일러스트·메뉴 아이콘·거래 예시는 제거했습니다. |

**뱅킹 화면은 이 디렉터리에서만 수정**합니다. 독립 앱과 vendor는 제거했으며, 뱅킹 전용 개발 서버·빌드·배포 산출물은 만들지 않습니다. `user-web`을 실행하고 빌드하면 뱅킹 화면이 함께 포함됩니다.

CI의 프런트엔드 대상은 `user-web`, `admin-web`입니다. 배포 시에도 두 웹 산출물만 전달하며, 새 릴리스에는 별도 `won-banking-web` 디렉터리가 없습니다. 기존 배포의 `--delete-delay` 동기화 설정이 재사용하는 staging 경로의 이전 파일도 정리합니다.

운영서버의 `/usr/local/bin/wonday-promote`와 nginx 설정은 저장소 밖에서 관리하므로 별도 확인이 필요합니다.

```bash
sudo grep -n 'won-banking-web' /usr/local/bin/wonday-promote
sudo nginx -T 2>&1 | grep -n -C 3 'won-banking-web'
```

승격 스크립트에 독립 앱의 파일 필수 검사가 남아 있다면 제거합니다. nginx가 독립 앱을 가리키고 있다면 실제 접근 경로를 확인해 통합 화면으로 이동하도록 변경한 뒤 `sudo nginx -t`와 reload를 수행합니다. 새 릴리스 활성화 후 `/srv/wonday/app/current/won-banking-web`이 없는지 확인합니다. 과거 릴리스는 롤백 보관 대상이므로 이번 정리에서 삭제하지 않습니다.

이 화면의 가입·로그인·거래 내역은 체험용 UI입니다. 이번 소스 통합은 원뱅킹 백엔드 API를 새로 연결하는 작업을 포함하지 않습니다.

검증 명령은 `user-web`에서 실행합니다.

```bash
node --test --test-concurrency=1 tests/banking-integration.test.mjs tests/banking-history.test.mjs tests/banking-available-actions.test.mjs
npm run lint
npm run build
npm run test:browser -- tests/browser/banking-layout.spec.mjs tests/browser/banking-ui-polish.spec.mjs
npm run test:banking-production
```
