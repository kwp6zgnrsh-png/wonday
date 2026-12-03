# 실행 명령

## 서버 (farm-api 폴더, JDK 21)

- exit 0 `./gradlew --offline unitTest --tests '*JobPostingSearchPolicyTest'` → `logs/server-1-existing-policy.log`
- exit 0 `./gradlew --offline unitTest --tests '*JobPostingSearchRulesTest' --tests '*WorkerJobPostingSearchServiceTest' --tests '*PostingRegionApiTest' --tests '*WorkerJobPostingSearchApiTest' --tests '*SearchRegionCatalogTest' --tests '*JobPostingSearchPolicyTest'` → `logs/server-2-new.log`
- exit 1 기존 24개 클래스, 픽스처 보완 전 → `logs/server-3a-existing-as-received.log`
- exit 0 같은 24개 클래스, 보완 후 → `logs/server-3-existing.log`
  - WorkerJobPostingQueryServiceTest WorkerJobPostingApiTest JobPostingReadContractMvcTest JobPostingReadContractAdviceTest JobPostingServiceTest JobPostingWorkGroupServiceTest JobPostingApiTest JobPostingWorkGroupApiTest JobPostingErrorHandlerTest JobLocationServiceTest JobLocationApiTest JobLocationQueryTest JobLocationRequestTest CreateJobPostingRequestJsonNotationTest CreateJobPostingRequestJsonTest CreateJobPostingRequestValidationTest WorkGroupRequestJsonTest WorkLocationTinyExponentTest WorkScheduleValidatorTest ApplicationRoundQueryDeclarationTest WorkGroupOnlyContractTest DemoWorkCancellationAllFixtureServiceTest JobPostingQueryServiceTest WorkGroupUpdateServiceTest

## 프런트 (user-web 폴더, 파일마다 따로 순서대로)

환경: `FARM_TEST_VITE_CACHE_DIR=<검증 전용 임시 폴더>`, `FARM_TEST_VITE_CONFIG_LOADER=runner`

- `node --test tests/<파일>.test.mjs` → `logs/front-new-<파일>.log`, `logs/front-existing-<파일>.log`, 받은 모델 테스트 첫 실행은 `logs/front-1-existing-model.log`
- exit 1: server-search-hook, server-search-screen, server-search-app (결함 재현). 나머지 최종 실행은 exit 0.
- 보완 전 exit 1 4개 파일: `logs/as-received/`
