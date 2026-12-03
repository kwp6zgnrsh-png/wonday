# 뱅킹 화면

`WooriBankingApp.tsx`가 `BankingScreen.tsx`를 직접 렌더링합니다. iframe이나 별도 HTML 페이지를 사용하지 않습니다.

- `runtime.js`: 기존 `public/won-banking-onboarding` 실행 파일에서 화면 코드를 옮기고 읽기 가능한 형태로 정리했습니다. 포함되어 있던 React·ReactDOM 배포 코드는 제거하고 `user-web`의 React를 공유합니다. 별도 `won-banking-web` 프로젝트와는 자동 동기화하지 않습니다.
- `honey-pick.js`, `global-jobs.js`: 꿀머니와 일자리 화면.
- CSS·이미지·폰트: 같은 디렉터리에서 Vite가 함께 빌드합니다.
- `BankingScreen.tsx`: 같은 페이지의 Shadow DOM에 직접 마운트하여 스타일을 격리합니다. 화면 전용 URL 상태를 사용하고 보험·급여계좌·납부 동작은 전달받은 콜백을 호출합니다. 화면 종료 시 루트·이벤트·타이머를 해제합니다.

반응형 스타일은 외부 브라우저 폭 대신 화면 컨테이너 크기를 기준으로 동작합니다. 기존 실행 파일에만 있던 수정 사항을 보존했으므로, 향후 화면 코드는 이 디렉터리에서 수정합니다.

검증: `node --test tests/banking-integration.test.mjs`
