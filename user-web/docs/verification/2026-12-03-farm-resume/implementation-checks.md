# 이력서 구현·정적 확인 기록

- 폴더: C:/Users/HCB/.codex/worktrees/farm-resume/wonday
- 브랜치: codex/farm-resume
- 기반 origin/main: d7f600bef136b0aeefc69c36abb0e594a0c9556d
- 서버 GET/PUT 본인 이력서, WORKER/DB 역할 검사·회원 잠금·전용 버전·동일 본문 재확인을 추가했다.
- MY 기존 카드·폼에 서버 조회·빈 내용·차량 미입력·비교·초안·미확정·계정 변경 숨김을 연결했다.
- App의 기존 브라우저 이력서 읽기/저장 연결은 제거했다. 해당 저장소는 삭제·자동 이관하지 않는다.
- V21은 테이블 추가만 한다. V19·V20 통합 전 배포하지 않는다. 고용주 공개·지원 사본은 포함하지 않는다.

## 수행한 정적 검사
- Java compileJava/compileTestJava --offline -x test: 통과. ResumeServiceTest.class·ResumeApiTest.class 생성 확인.
- 전체 프런트 TypeScript noEmit·incremental=false: 통과.
- 새 API·훅·컴포넌트 및 변경 프로필 컴포넌트 ESLint --no-cache: 통과.
- 새 테스트 파일은 node --check 문법 검사만 수행한다.
- git diff --check 및 신규 파일 줄 끝 공백 확인.

## 실행하지 않은 것
단위 테스트·통합 테스트·실제 DB·Flyway·서버 기동·실제 브라우저·카카오/외부 API·커밋·스테이징·푸시는 실행하지 않았다.
테스트 중인 다른 worktree를 수정하지 않았다. 새 worktree에만 기존 node_modules를 읽는 junction을 만들었다. 공유 Vite 캐시는 실행하지 않았다.

## 다음 검증
서버 ResumeServiceTest·ResumeApiTest, 프런트 farm-resume-api·hook·screen·app부터 단위 검증한다. 기존 MY·인증 관련 App 테스트에 새 GET /api/farm/me/resume 모의 응답이 필요할 수 있다. FlywayMigrationTests는 소스 컴파일·정적 확인만 한다. 기존 보안·역할·정보 숨김 기대값을 약화하지 않는다.
소스 컴파일 및 정적 통과는 단위 테스트·실제 서버 동작 통과를 의미하지 않는다.
