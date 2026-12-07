## Wonday

농업 플랫폼과 보험 서비스를 함께 개발하는 저장소다.

새 10분 기상 CSV와 작업일정으로 ECOD·작업군별 위험지수·지급액을 계산하는 [기상 추론 파이프라인](worker/code/pipeline/README.md)을 제공한다. 모델·가중치·지급 기준은 저장된 최종 버전을 적용한다.

성능·금액표 재현과 코드 구성은 [기상 모델 안내](worker/README.md)를 따른다.

로컬에서는 MySQL·RabbitMQ·Redis를 Docker Compose로 띄우고, 두 Spring Boot API와 두 React 웹은 각각 실행한다.

---

## **준비**

- Git, JDK 21, Node.js 26.13.1, npm, Docker Desktop

---

## **최초 설정**

```bash
git clone https://github.com/kwp6zgnrsh-png/wonday.git
cd wonday
```

루트에 로컬 환경 파일을 한 번 만들어야 한다.

macOS·Linux에서는 `cp .env.example .env`

Windows PowerShell에서는 `Copy-Item .env.example .env`를 실행한다.

**이미 `.env`가 있으면 복사로 덮어쓰지 않는다.** 기존 MySQL·RabbitMQ 비밀번호와 암호화 키는 유지하고, 아래 Redis 항목만 추가하거나 갱신한다.

| 루트 `.env` 항목 | 설정할 값 |
| --- | --- |
| `MYSQL_PORT` | 내 PC에서 접속할 포트. 기본값은 `3306` |
| `MYSQL_ROOT_PASSWORD` | 로컬 MySQL 관리자 비밀번호 |
| `MYSQL_PASSWORD` | 두 API가 사용하는 MySQL 계정 `wonday`의 비밀번호 |
| `RABBITMQ_PASSWORD` | 보험 API와 RabbitMQ 관리 화면에서 사용하는 계정 `wonday`의 비밀번호 |
| `REDIS_PASSWORD` | 아래 명령으로 생성한 64자리 hex 비밀번호. 자리표시자는 사용 불가 |
| `REDIS_HOST` | 로컬 API 기준 `127.0.0.1` |
| `REDIS_PORT` | 기본 `6379`. 기존 Redis가 사용 중이면 비어 있는 포트로 변경 |
| `REDIS_BIND_ADDRESS` | 로컬에서는 `127.0.0.1` |
| `SESSION_TIMEOUT` | 기본 `30m` |

**Redis 비밀번호 생성은 Compose 실행 전에 완료한다.** macOS·Linux에서는 다음 명령을 사용한다.

```bash
openssl rand -hex 32
```

Windows PowerShell에서는 다음 명령을 사용할 수 있다(OpenSSL 설치 불필요).

```powershell
$redisBytes = New-Object byte[] 32
$redisGenerator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$redisGenerator.GetBytes($redisBytes)
$redisGenerator.Dispose()
-join ($redisBytes | ForEach-Object { $_.ToString('x2') })
```

생성한 값을 기존 `.env`의 `REDIS_PASSWORD=` 뒤에 저장한다. 항목이 없으면 추가한다.
`replace-*`·`change-*` 자리표시자, 32자 미만, 영문·숫자·`_`·`-` 외의 문자는 Redis 시작 시 거부한다.
세 API도 같은 `.env`의 Redis 연결 값을 사용한다.

첫 실행 전에 예시 비밀번호를 각자 정한 로컬 값으로 바꾼다.
Git에는 `.env.example`만 공유한다.

---

## nvm 설치

### Windows
```bash
# 1. NVM for Windows 설치
winget install --id CoreyButler.NVMforWindows --exact

#PowerShell을 닫고 관리자 권한으로 다시 열기

# 2. Node.js 26.13.1 설치 및 사용
nvm install 26.13.1
nvm use 26.13.1

# 3. Node.js와 npm 버전 확인
node -v   # v26.13.1
npm -v    # 11.20.0
```

### macOS
```bash
# 1. nvm 다운로드 및 설치
curl -o- https://raw.githubusercontent.com/nvm-sh/nvm/v0.40.1/install.sh | bash

# 2. 현재 터미널에서 nvm 불러오기
source "$HOME/.nvm/nvm.sh"

# 3. Node.js 26.13.1 다운로드 및 설치
nvm install 26.13.1

# 4. 사용 중인 Node.js 버전 확인
node -v       # v26.13.1
nvm current   # v26.13.1
```



## **실행 순서**

### **1. MySQL·RabbitMQ·Redis**

앞 단계에서 `.env`의 Redis 비밀번호를 생성·저장한 뒤 저장소 루트에서 실행한다.
`--wait`는 세 서비스의 healthcheck 성공까지 기다린다.

```bash
docker compose -f compose.yaml -f compose.local.yaml up -d --wait
docker compose -f compose.yaml -f compose.local.yaml ps
```

기존 MySQL·RabbitMQ만 관리할 때는 아래 경로를 유지한다. `compose.yaml`은 Redis를 참조하지 않아
`REDIS_PASSWORD`가 없는 기존 `.env`로도 설정 조회·기동이 가능하다. 이 명령만으로는 Redis 세션을 쓰는 API의 실행 준비가 끝나지 않는다.

```bash
docker compose -f compose.yaml up -d --wait
```

기존 볼륨을 지우는 `down -v`는 실행하지 않는다.

처음 생성된 MySQL 볼륨에는 `farm_db`와 `insurance_db`가 만들어진다. 

각 API를 처음 실행하면 Flyway가 담당 DB의 테이블을 생성한다. 

RabbitMQ 관리 화면은 localhost:15672에서 열 수 있다.

### **2. API 두 개**

각 행을 저장소 루트에서 연 별도 터미널에서 실행하거나,
IntelliJ에서 각 모듈의 Gradle 프로젝트를 열고 표에 나온 애플리케이션 클래스를 실행한다

| 서비스 | 실행 폴더 | macOS·Linux | Windows PowerShell | 접속 확인 |
| --- | --- | --- | --- | --- |
| 보험 API `InsuranceApiApplication` | `cd insurance-api` | `./gradlew bootRun` | `.\gradlew.bat bootRun` | localhost:8080 → 보험 API 실행 중 |
| 농업 API `FarmApiApplication` | `cd farm-api` | `./gradlew bootRun` | `.\gradlew.bat bootRun` | localhost:8081 → 플랫폼 API 실행 중 |

두 API는 저장소 루트 또는 해당 API 폴더를 작업 디렉터리로 실행하면 루트 `.env`를 읽는다.

### **3. 사용자 웹과 관리자 웹**

각 웹도 별도 터미널에서 실행한다. 

처음 클론했거나 `package-lock.json` 변경을 받은 경우 해당 폴더에서 `npm ci`를 실행한다.

이후에는 `npm run dev`로 시작한다.

| 서비스 | 실행 폴더 | 최초 설치 | 실행 | 접속 확인 |
| --- | --- | --- | --- | --- |
| 사용자 웹 | `cd user-web` | `npm ci` | `npm run dev` | localhost:5173 |
| 관리자 웹 | `cd admin-web` | `npm ci` | `npm run dev` | localhost:5174 |

#### 시간 기준과 보험 코드 주석

업무 날짜·한국 시간의 기준 표기는 `GMT+9`로 통일한다. DB 저장과 서로 다른 시각의 비교는 UTC(`GMT+0`)를 유지한다.

| 구분 | 기준 |
| --- | --- |
| 신규 작업지 시간대·약정 근무일·보장 1년의 달력 계산 | `GMT+9` |
| 계약·사건·접수 시각의 DB 컬럼과 내부 비교 | UTC, MySQL `DATETIME(6)` 정밀도 |
| 보험 API 응답 일시 | GMT+9, ISO 8601 `+09:00` 명시 |
| 농업 근무 상세·변경 기록 JSON의 DB 원본 | 수신한 작업지 시간대와 오프셋 보존. 신규 농업 약정은 `GMT+9`, 시각은 `+09:00` |
| 취소 허용 기간 | 약정 작업지 기준 근무 전날 00:00 이상, 근무 시작 시각 미만. 비교는 UTC로 변환 |

예를 들어 `2026-11-24T08:00:00+09:00`과 UTC `2026-11-23T23:00:00`은 같은 순간이다. 보험 API는 응답 일시를 `+09:00`으로 반환한다. 클라이언트는 오프셋을 포함해 해석하며 `Z`를 붙이거나 다시 9시간을 더하지 않는다. [적용 API·원문 보존 규격](insurance-api/docs/api-time.md)을 참고한다. 원본 스냅샷과 이미 저장된 시각은 표기 통일을 이유로 다시 쓰지 않는다.

보험 코드 주석은 메서드의 책임과 트랜잭션·잠금·시간 변환이 필요한 이유를 설명한다. 중복·제외·실패 후 재시도처럼 다음 동작이 달라지는 지점에도 판단 근거를 남긴다. 단순 대입·조회 코드를 그대로 반복하는 주석은 추가하지 않는다.

#### 보험 상품 조회 API

프로젝트 서비스용 **WON데이 농작업 기상안심보험** 단일 연간 상품 데이터는 별도 SQL로 수동 등록한다. 현재 확정 상품의 연 보험료는 139,000원이며 12회로 나누어 납부한다. 보험기간은 한국 시간 기준 가입일부터 1년이고 보장은 가입 즉시 시작한다. 신규 계약 생성 시 상품 버전의 확정 보험료 규칙을 검증해 회차별 청구를 함께 저장한다. 보험료 직접 납부와 동의한 계약의 자동출금은 원뱅킹 내부 모의 계좌를 사용한다. 과거의 `premiumTerms.status=PENDING_PRICING`은 미정 상태이며 `amount=0`을 뜻하지 않는다. 해당 버전을 현재 확정 납부 규칙으로 취급하지 않는다. [상품 기준](insurance-api/docs/annual-project-product.md)과 [보험료 납부·자동출금 안내](insurance-api/docs/premium-payments.md)를 참고한다.

로그인 전에도 상품을 조회할 수 있다. 로컬 웹에서는 다음 상대 경로를 호출한다. Vite가 보험 API(8080)의 `/api/products` 경로로 전달한다.

| 기능 | 로컬 웹 경로 | 보험 API 경로 | 응답 |
|---|---|---|---|
| 상품 목록 | GET /api/insurance/products | GET /api/products | 상품 요약 배열. 조회 대상이 없으면 빈 배열 |
| 상품 상세 | GET /api/insurance/products/{productId} | GET /api/products/{productId} | product 요약과 termsText, eligibleWorkGroups, stationSelectionRule, windowRule, indexRules, payoutRules. 조회 대상이 없으면 404 |

상품의 판매 상태는 `ACTIVE`로 사용한다. 약정의 판매 시작 시각은 포함하고 종료 시각은 제외하며, 종료 시각이 비어 있으면 계속 판매한다. 같은 상품에 현재 판매 가능한 버전이 여러 개면 versionNo가 가장 높은 하나를 반환한다. 판매 전·종료·약정 없는 상품은 목록에서 숨기고 상세 조회는 404로 응답한다.

목록의 각 항목과 상세의 `product`에는 id, productCode, name, description, productVersionId, versionNo, salesStartAt, salesEndAt, premiumTerms, coveragePeriod가 포함된다. premiumTerms와 각 규칙은 DB JSON 구조를 그대로 JSON으로 반환한다. 현재 판매는 `windowRule.coveragePeriod`가 정확히 `P1Y`인 최신 판매 버전만 허용하며, 같은 값에서 응답의 `coveragePeriod`와 가입 만기를 계산한다. 기간 미정·단기 버전은 목록에서 제외하고 상세는 404, 해당 버전의 신규 가입은 409로 차단한다. 미래 연간 버전은 판매 시작 시각이 되기 전까지 조회·가입할 수 없다. 기존 계약 조회는 이 판매 필터를 적용하지 않는다.

회원가입의 선택적 `platformConsentDraft`는 개정 본문 식별자 `farm-platform-v3-draft`만 새로 제출할 수 있다. 서버가 버전과 필수 항목을 검증한 후 제출된 버전을 저장한다. 이전 `farm-platform-v2-draft` 기록은 조회 시 버전과 선택값을 그대로 반환하며 새 버전으로 덮어쓰지 않는다. 기존 v2 자료는 과거 문서 기록이며 현재 가입 화면의 개정 본문과 구별한다. 실제 농업 계정 연동 동의 버전 `farm-platform-v1`은 변경하지 않는다.

이번 구현에서 판매 기간의 DB 일시는 UTC로 해석한다. 응답의 salesStartAt·salesEndAt은 같은 순간의 GMT+9 `+09:00` 일시다. 상품 등록·약정 데이터 입력은 별도 관리하며, 테스트의 예시 금액과 기준은 테스트용 값이다.

#### 기상 수집 기반

기상 원본 수집·경기 24개 관측소 기준정보·최근접 조회 API는 [기상 수집 기반 문서](insurance-api/docs/weather-foundation.md)를 참고한다.
실패 작업 조회·수동 재시도·요청 키와 중단 복구는 [기상 수집 이력·재시도 문서](insurance-api/docs/weather-collection-retry.md)를 참고한다.
관측소 좌표는 V12가 고정 24개를 한 번 적재하며, 신규 접수별 최근접 선정·저장과 기존 접수의 관리자 선정은 [접수별 관측소 선정](insurance-api/docs/claim-weather-station.md)을 따른다. 정기·수동 관측소 동기화는 사용하지 않는다.
관리자가 날짜를 지정해 원본을 보관하는 단계이며 자동 기상 배치·모델 집계·RabbitMQ 전송은 아직 연결하지 않는다.

#### 보험 회원 내·외국인 구분과 식별정보 저장

`POST /api/auth/signup`(웹: `/api/insurance/auth/signup`)에 `nationalityType`을 추가한다.
허용값은 `DOMESTIC`, `FOREIGN`이며 가입·본인 조회 응답에도 같은 필드를 반환한다.
기존 요청의 필드 생략 또는 null은 내국인 가입으로 유지하고, 알 수 없는 코드·숫자 순번은 400으로 거부한다.
계정 생성 때는 기존처럼 이름·로그인 ID·비밀번호를 받고 식별정보는 농업 계정 연동 또는 보험 상품 가입 단계에서 확인한다.
내·외국인 모두 WORKER 계정을 사용한다. Spring Security의 서버 세션과 `INSURANCESESSION` 쿠키, CSRF·BCrypt 인증은 유지한다.
본인 조회는 세션의 회원 ID로 DB를 읽으므로 세션에 내·외국인 속성을 추가하지 않는다.

보험 서버 실행 전 `INSURANCE_IDENTITY_ENCRYPTION_KEY`에 **무작위 32바이트의 Base64**를 설정해야 한다.
키가 없거나 형식이 잘못되면 시작을 중단한다. 아래 PowerShell 예시는 키를 화면에 출력하지 않고 현재 프로세스 환경에만 설정한다.
실제 운영은 비밀 설정에 보관하고 배포·재시작 시 같은 키를 전달한다. 테스트 리소스의 공개 키는 운영에 사용하지 않는다.

```powershell
$identityKeyBytes = [byte[]]::new(32)
$identityRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$identityRandom.GetBytes($identityKeyBytes)
$identityRandom.Dispose()
$env:INSURANCE_IDENTITY_ENCRYPTION_KEY = [Convert]::ToBase64String($identityKeyBytes)
```

V7은 회원 구분·식별번호 종류·암호문 컬럼을 추가한다. 기존 평문 번호의 암호화는 농업 서버처럼 별도 Java 명령으로 수행한다.
`migrateMemberIdentity`의 기본은 미리보기이며, 직접 확인한 내국인 회원 ID와 `-PapplyIdentityMigration=true`를 명시해야 반영한다.
명령은 전체 웹 앱을 시작하지 않고 전용 JPA 팩토리를 사용한다. 암호문 저장·평문 제거를 같은 트랜잭션에서 처리한다.
기존 식별정보가 없는 회원은 추측해서 채우지 않으며, 이미 이관된 회원은 기존 키로 검증하고 암호문을 유지한다.

V8은 기존 적용 이력의 버전·JDBC 유형·클래스명·체크섬을 유지하는 호환 마커다. `@Component`나 자동 암호화 기능은 없다.
서버는 SQL 마이그레이션 완료 후 평문이 남아 있으면 시작을 중단하고 수동 이관을 안내한다. 이 검사는 번호·암호문을 변경하지 않으며
실패한 V8 이력을 만들지 않는다. V8을 SQL로 교체하거나 이력을 삭제·자동 repair하지 않는다.

실행 환경에 기존 `INSURANCE_IDENTITY_ENCRYPTION_KEY`, `MYSQL_USER`, `MYSQL_PASSWORD`를 전달하고 대상 URL을 명시한다.
아래 명령은 `.env`를 자동으로 읽지 않는다. 이관 전 기존 앱을 중단하고 DB를 백업한다.

```powershell
cd insurance-api
$env:INSURANCE_IDENTITY_MIGRATION_JDBC_URL = "jdbc:mysql://127.0.0.1:3306/insurance_db"
.\gradlew.bat migrateMemberIdentity -PconfirmedDomesticMemberIds=11,12
.\gradlew.bat migrateMemberIdentity -PconfirmedDomesticMemberIds=11,12 -PapplyIdentityMigration=true
```

미리보기·적용 결과에는 건수만 출력한다. 실행 순서·V8 적용 전/후 호환·오류 처리는
[보험 개인정보 수동 이관 문서](insurance-api/docs/member-identity-migration.md)를 따른다.

새 가입도 평문을 저장하지 않으며 기존 평문 컬럼은 호환 확인을 위해 빈 상태로 남긴다.
암호화는 매번 새 nonce를 사용하고 회원 ID·식별번호 종류도 인증하므로 암호문 변조·다른 회원으로 복사하면 복호화가 실패한다.
키 자동 생성·매 재시작 재발급·다른 키로 임의 교체는 금지한다. 이전 키를 잃으면 기존 암호문을 복구할 수 없다.
번호·암호문·키는 회원 및 계약 API 응답에 포함하지 않는다.

농업 V2가 준비되면 `FARM_WORKER_VERIFICATION_V2_ENABLED=true`로 내·외국인의 공통 근로자 확인을 활성화한다.
기본값 false에서는 기존 내국인 API를 유지하고 외국인 농업 연동·상품 가입은 503 `FOREIGN_VERIFICATION_NOT_READY`로 처리한다.
리워드·은행 앱·송금 기능과 별도로 적용하는 설정이며, 실제 농업 V2 배포·통신 검증 후 활성화한다.

#### 농업 서버용 보험 가입 상태 조회

농업 서버가 지원 완료 시 가입 안내 생략 여부를 확인하는 내부 API는
`GET /api/internal/farm/workers/{workerId}/insurance-status`다.
`FARM_TO_INSURANCE_SERVICE_TOKEN`으로 인증하며 `INSURED`·`NOT_INSURED`·`LINK_REQUIRED`만 반환한다.
기존 연결·계약을 읽기만 하고 동의 버전 비교는 하지 않는다.
[농업 담당자 전달용 요청·응답·오류 규격](insurance-api/docs/farm-insurance-status-api.md)을 참고한다.

#### 보험 가입 전 농업 계정 연동

| 보험 API | 동작 |
|---|---|
| `GET /api/platform/link` | 본인의 연동·동의 상태 조회. 농업 서버 호출 없음 |
| `POST /api/platform/link` | 연동 동의·본인 확인 후 연결 저장. 신규·재요청 모두 200 |

웹 경로는 `/api/insurance/platform/link`다. 두 API는 `INSURANCESESSION`의 근로자 회원만 사용하며,
POST에는 기존 CSRF 헤더가 필요하다. 회원·농업 근로자 ID를 요청으로 받지 않으며 응답은 `Cache-Control: no-store`다.

등록 요청 예시:

```json
{
  "platformConsentAccepted": true,
  "consentVersion": "farm-platform-v1",
  "identity": {
    "name": "TEST WORKER",
    "phone": "01000000000",
    "nationalityType": "DOMESTIC",
    "identityNumber": "0000000000000"
  }
}
```

외국인은 `nationalityType=FOREIGN`과 외국인등록번호를 사용한다. 예시 번호는 형식 설명용이다.
화면에서 GET의 requiredConsentVersion에 해당하는 동의를 받고 같은 버전을 POST로 전달한다.

```json
{
  "linked": true,
  "consentRequired": false,
  "requiredConsentVersion": "farm-platform-v1",
  "consentVersion": "farm-platform-v1",
  "consentedAt": "2026-11-27T18:00:00.123456+09:00"
}
```

- 연결이 없거나 철회·미확인 상태이면 GET은 200, linked=false, consentRequired=true이며 consentVersion·consentedAt은 null이다.
  활성·확인된 기존 연결의 버전이 현재와 다르면 linked=true, consentRequired=true로 재동의 필요를 알린다.
- 같은 회원·농업 계정·동의 버전의 재요청은 기존 연결과 동의 시각을 유지한다. 원격 본인 확인은 매번 수행한다.
  다른 버전 재동의는 이전 연결을 철회 처리하고 새 연결을 추가하며 기존 리워드·근무 이력을 보존한다.
- 본인 확인은 기존 V1/V2 설정을 따른다. 원격 응답 대기 중 DB 쓰기 트랜잭션·잠금을 유지하지 않으며,
  저장 시 회원 잠금으로 역할·내외국인 구분을 다시 검사하고 연락처·식별번호 암호문·연결/동의를 함께 저장한다.
- 이 API는 보험 계약을 만들지 않는다. 연동 직후 급여 계좌·리워드 확인이 가능하고 기존 보험 가입도 같은 연결을 재사용한다.
  기존 platform_link·member 및 활성 회원/근로자 UNIQUE를 사용하므로 새 DB 마이그레이션은 없다.
- 400: 동의 누락·잘못된 본인 확인 형식. 401/403: 미인증·근로자 권한 없음.
  409 `CONSENT_VERSION_MISMATCH`: 현재 동의 버전 재확인 필요.
  409 `NATIONALITY_TYPE_MISMATCH`: 회원 내외국인 구분 불일치.
  409 `PLATFORM_LINK_CONFLICT`: 다른 계정 연결 충돌(동시 등록의 DB UNIQUE 위반 포함).
  기존 농업 본인 확인 오류 `INVALID_REQUEST`(400), `WORKER_IDENTITY_NOT_MATCHED`(404),
  `WORKER_IDENTITY_AMBIGUOUS`(409), `INVALID_PLATFORM_RESPONSE`(502),
  `FOREIGN_VERIFICATION_NOT_READY`·`FARM_SERVICE_UNAVAILABLE`(503)도 그대로 반환한다.
  실패하면 연락처·연결을 일부 저장하지 않으며 같은 요청으로 재시도할 수 있다.
- 외부 근로자 ID·식별번호·암호문은 반환하지 않는다. 동의 시각은 DB UTC(마이크로초), 응답 ISO 8601 `+09:00`, 화면 GMT+9다.
  연동 철회 API와 실제 농업 통신 검증은 후속 작업이다.

#### 본인 급여 계좌 등록 상태 조회

보험 서버 `GET /api/platform/salary-account`(웹: `/api/insurance/platform/salary-account`)는 로그인한 근로자의
활성 농업 연결로 현재 급여 계좌 등록 여부와 은행 코드만 조회한다. `INSURANCESESSION` 쿠키를 사용하며 GET에는 CSRF가 필요 없다.
요청에 회원·근로자 ID를 받지 않는다. 관리자·미인증 요청은 거부하며, DB의 현재 회원 역할도 확인한다.

```json
{"registered": true, "bankCode": "020"}
```

타 은행도 동일하게 해당 3자리 문자열 코드를 반환한다. 미등록은 오류가 아니라 아래와 같은 200 응답이다.

```json
{"registered": false, "bankCode": null}
```

- 농업 호출: `GET /api/internal/insurance/workers/{workerId}/salary-account`, 기존 서버 Bearer 토큰 사용.
- 농업 응답의 workerId가 요청과 같은 양의 정수인지, registered가 JSON boolean인지 검사한다.
  등록 상태는 3자리 문자열 bankCode가 필수이고 미등록 상태는 bankCode가 명시적으로 null이어야 한다.
- 유효 연결은 철회되지 않고 확인된 양의 근로자 ID·동의 버전이 있는 연결이다. 조회 전후 JPA 값 프로젝션으로
  연결 ID·근로자 ID·동의 버전·현재 회원 역할을 다시 읽어 철회·연결 교체·버전 변경을 검사한다.
  농업 응답을 기다리는 동안 DB 트랜잭션이나 행 잠금을 유지하지 않는다.
- 계좌번호·예금주·잔액·거래 내역·외부 근로자 ID·리워드 대상 여부는 응답하지 않는다. 결과와 업무 오류는 `Cache-Control: no-store`로 반환한다.
- 이 GET은 상태를 저장하거나 리워드를 판정하지 않는다. 다시 요청하면 유효 연결로 재조회한다.
  판정·이력 저장은 아래의 별도 POST API를 사용한다.

| 상태 | 코드·처리 |
|---|---|
| 401 / 403 | 기존 세션 인증·근로자 권한 검사. DB 역할 불일치는 `WORKER_ACCOUNT_REQUIRED` |
| 409 | `PLATFORM_LINK_REQUIRED`: 활성·확인된 농업 연결이 필요함 |
| 409 | `PLATFORM_LINK_CHANGED`: 조회 도중 연결·동의가 변경됨. 다시 조회 필요 |
| 404 | `WORKER_NOT_FOUND`: 농업에 연결 대상 근로자가 없음. 미등록과 구분 |
| 502 | `INVALID_PLATFORM_RESPONSE`: 응답 형식·ID·등록 여부·은행 코드 오류 |
| 503 | `SALARY_ACCOUNT_QUERY_NOT_READY`: 조회 기능 미활성화 |
| 503 | `FARM_SERVICE_UNAVAILABLE`: 토큰 미설정·통신/시간 초과·그 밖의 농업 오류 |

`FARM_SALARY_ACCOUNT_QUERY_ENABLED`의 기본값은 false다. 농업의 **보험 서버용 내부 조회 API**가 준비된 후 활성화한다.
농업 마이페이지용 `/api/me/salary-account`와는 다른 API이며 그 세션을 보험 서버에서 사용하지 않는다.
실제 농업 통신 검증은 후속으로 진행하고, 이번 검증에서는 합의한 응답과 실패 사례를 모의 처리한다.

#### 급여 계좌 리워드 판정·이력

| 농업 조회 결과 | result | reasonCode |
|---|---|---|
| 등록됨, 은행 코드 `020` | `ELIGIBLE` | `WOORI_SALARY_ACCOUNT` |
| 등록됨, 다른 은행 | `INELIGIBLE` | `OTHER_BANK` |
| 미등록 | `INELIGIBLE` | `NO_SALARY_ACCOUNT` |
| 조회 실패·기능 미활성화 | `UNAVAILABLE` | `QUERY_FAILED` |

규칙 버전은 `salary-woori-v1`이며 **농업에 우리은행 급여 계좌를 등록했는지**만 판정한다.
은행 거래 실적·급여 입금 사실·할인 금액은 다루지 않으며, 판정만으로 할인·리워드를 지급하지 않는다.

| 보험 API | 동작 |
|---|---|
| `POST /api/rewards/salary-account/checks` | 현재 상태를 조회해 판정 이력 저장. 필수 헤더 `Idempotency-Key: <UUID>` |
| `GET /api/rewards/salary-account/latest` | 본인의 가장 최근 저장 이력. 이력 없으면 404 |
| `GET /api/rewards/salary-account/checks?limit=20&beforeId=42` | 본인 이력을 ID 내림차순 조회. limit 1~100, 첫 페이지는 beforeId 생략 |

웹에서는 `/api/rewards/` 대신 `/api/insurance/rewards/`를 사용한다. `INSURANCESESSION`으로 본인을 식별하며
요청에 회원·근로자 ID를 받지 않는다. POST에는 기존 CSRF 헤더도 필요하다. 성공 응답은 200과 `Cache-Control: no-store`다.

```json
{
  "id": 42,
  "result": "ELIGIBLE",
  "reasonCode": "WOORI_SALARY_ACCOUNT",
  "registered": true,
  "bankCode": "020",
  "sourceErrorCode": null,
  "ruleVersion": "salary-woori-v1",
  "checkedAt": "2026-11-26T18:00:00.123456+09:00",
  "recordedAt": "2026-11-26T18:00:00.234567+09:00"
}
```

- 같은 회원·같은 UUID는 기존 이력을 그대로 반환한다. 대소문자 UUID는 동일하게 취급한다.
  **새 조회·실패 후 재조회에는 새 UUID**를 사용한다. 이미 저장된 실패도 같은 키로는 바뀌지 않는다.
  DB 저장 자체가 실패해 이력이 없다면 같은 키로 재시도할 수 있다.
- 동시 중복 요청의 읽기 전용 농업 호출은 중복될 수 있지만 저장 이력과 반환 판정은 한 건이다.
- 예상된 농업 404·502·503은 `UNAVAILABLE`로 기록하고 registered·bankCode를 null로 둔다.
  sourceErrorCode는 `WORKER_NOT_FOUND`, `INVALID_PLATFORM_RESPONSE`, `FARM_SERVICE_UNAVAILABLE`,
  `SALARY_ACCOUNT_QUERY_NOT_READY` 중 하나다. 미등록·타 은행으로 처리하지 않는다.
- 인증·권한 오류(401/403), 잘못된 키·페이지(400), 유효 연결 없음·조회 중 연결 변경(409)은 이력을 만들지 않는다.
  저장 직전 회원 역할과 연결·동의를 잠금으로 다시 확인한다. 농업 응답 대기 중에는 DB 잠금을 잡지 않는다.
- 목록 응답은 `{items, hasMore, nextBeforeId}`다. hasMore가 true이면 nextBeforeId를 다음 beforeId로 전달한다.
  최신 이력은 **가장 최근 저장된 판정**이며 실시간 자격 보장이 아니다. 최신이 UNAVAILABLE이면 과거 성공으로 대체하지 않는다.
  동의 철회 후에도 현재 근로자 회원은 본인의 과거 이력을 조회할 수 있다.
- V9가 `salary_reward_check`를 추가한다. 판정·사유·등록 여부·은행 코드·연결/동의 근거·확인/저장 시각·규칙 버전을
  새 행으로 보존하며 계좌번호·신분증 번호·외부 오류 원문·할인 금액은 저장하지 않는다.
  회원+요청 키 UNIQUE와 연결+회원 복합 FK로 중복 저장과 다른 회원 연결 사용을 차단한다.
- 시각은 DB UTC(마이크로초), 응답 ISO 8601 `+09:00`이며 화면은 GMT+9로 표시한다.
  새 스케줄러나 설정은 없고 기존 `FARM_SALARY_ACCOUNT_QUERY_ENABLED=false` 기본값을 유지한다.
  실제 농업 통신 검증은 후속 작업이며 테스트는 모의 응답을 사용한다.

보험 MY에서는 급여계좌 리워드 **대상 여부만** 확인할 수 있다. 사용자가 버튼을 누르면 기존 판정 POST를 호출하고,
같은 응답의 등록 은행·대상/비대상/확인 불가·GMT+9 확인 시각을 표시한다. 조회 실패를 미등록으로 간주하지 않는다.
MY 자동 확인·과거 판정 이력 화면·리워드 종류/금액/할인은 적용하지 않는다.
확인 요청이 미확정이면 같은 UUID로 결과를 복구하고 정상 응답 후 새 확인은 새 UUID를 사용한다.
UI 상세와 테스트 범위는 [보험 웹 실행 안내](user-web/README.md)를 참고한다.

#### 보험 상품 가입·농업 플랫폼 연동

농업 서버와의 확인 API는 서버용 Bearer 토큰으로 인증한다. 농업 로그인 세션·CSRF를 전달하지 않는다.

| `FARM_WORKER_VERIFICATION_V2_ENABLED` | 확인 경로 | 대상·요청·응답 |
|---|---|---|
| false (기본값) | `POST /api/internal/insurance/worker-verifications` | 내국인만. 기존 `residentRegistrationNumber` 요청과 workerId·name·phone 응답 유지 |
| true | `POST /api/internal/insurance/v2/worker-verifications` | 내·외국인 공통. nationalityType·identityNumber 요청, workerId·name·phone·nationalityType 응답 |

보험 측 V2 연동 코드는 제공하지만 현재 농업 main에는 V2 경로가 없으므로 기본값을 유지한다.
농업 담당자의 V2 구현·배포 후 true로 전환하고 실제 서버 통신을 검증한다. V2의 404·인증 오류·통신 오류 때
기존 API로 자동 재전송하지 않는다. 외국인등록번호를 기존 내국인 API로 전송하지 않는다.

보험 회원가입과 로그인 후 `POST /api/contracts`로 상품에 가입한다. 로컬 웹의 경로는 `/api/insurance/contracts`다. 기존 인증과 동일하게 세션 쿠키와 CSRF 헤더를 보낸다.

```json
{
  "productVersionId": 7,
  "termsAccepted": true,
  "platformConsentAccepted": true,
  "consentVersion": "farm-platform-v1",
  "identity": {
    "name": "김가상",
    "phone": "010-0000-0000",
    "nationalityType": "FOREIGN",
    "identityNumber": "9001015000000"
  }
}
```

위 예시는 V2를 활성화한 외국인 가입 요청이며 가상 번호다. 내국인은 `nationalityType=DOMESTIC`과 주민등록번호를 사용한다.
두 동의가 모두 있어야 가입할 수 있다. 상품 상세가 제공한 productVersionId와 연동 상태의 requiredConsentVersion을 consentVersion으로 전달한다.
consentVersion은 필수 문자열(최대 64자)이다. 현재 필수 버전과 다르면 원격 본인 확인 전과 DB 저장 직전에
409 `CONSENT_VERSION_MISMATCH`로 거절하며 계약·동의·개인정보 변경을 저장하지 않는다.
클라이언트는 연동 상태를 다시 조회하고 동의 체크를 해제한 뒤 새 버전에 명시적으로 동의받아 요청한다.
이름 앞뒤 공백, 전화번호·식별번호의 하이픈과 공백을 정리한다. 이름·전화번호·식별번호·구분은 JSON 문자열로만 받고
전화번호는 10~11자리, 식별번호는 13자리 숫자인지 검사한다. 외국인 이름의 내부 공백·표기를 임의 변경하지 않는다.

기존 `identity.residentRegistrationNumber` 요청은 내국인 입력으로 계속 허용한다. 구분을 명시하면 DOMESTIC이어야 한다.
새 `identityNumber`에는 `nationalityType`이 필수이며 두 번호 필드를 함께 보내면 null·동일값이어도 400이다.
농업 서버에 보내는 JSON은 설정된 버전의 규격 하나로 변환한다. 번호를 응답하거나 오류 메시지에 넣지 않는다.

서버 설정에는 `FARM_API_BASE_URL`(로컬 기본값 http://127.0.0.1:8081)과 `FARM_API_SERVICE_TOKEN`을 사용한다.
인증 토큰이 설정돼야 확인 요청을 전송한다. 이름·전화번호가 요청과 일치하고 workerId가 양의 JSON 정수여야 한다.
V2는 응답의 `nationalityType`도 필수이며 요청과 같아야 한다. 잘못된 자료형·번호 범위·누락·불일치는 502로 처리한다.
연결·응답 시간 제한은 각각 3초다.

확인 성공 후 연락처·식별번호 종류·암호문, 농업 계정 연결, 계약을 하나의 트랜잭션으로 저장한다. 요청 본문에 보험 회원 ID를 받는 대신 로그인 세션의 회원을 사용한다. 연락처는 확인된 농업 서버 전화번호를 저장한다. 연동 동의에는 요청에서 확인한 버전을 저장하며 기본 필수 버전은 `farm-platform-v1`이다.

회원가입 때 선택한 내·외국인 구분과 요청이 다르면 원격 호출 전에 409 `NATIONALITY_TYPE_MISMATCH`로 거부한다.
사전 확인은 JPA 값 프로젝션으로 조회해 회원 엔티티를 캐시에 남기지 않으며, 원격 호출이 끝난 뒤 회원 행을
`PESSIMISTIC_WRITE`로 잠가 구분을 다시 확인한다. 구분 없는 기존 회원은 원격 확인·계약 저장이 모두 성공할 때만 확정한다.
내국인은 주민등록번호, 외국인은 외국인등록번호 종류로 기존 AES-GCM 암호문 컬럼에 저장한다. 이번 기능의 DB 마이그레이션은 없다.

신규 계약의 보장은 가입 즉시 시작하고 한국 시각의 같은 날짜·시각에서 1년 뒤 종료한다. 2026년 2월 10일 가입하면 2027년 2월 10일 같은 시각이 만기이며 만기 시각부터는 보장하지 않는다. 윤일 가입은 다음 해 2월 말일을 적용한다. 기존 계약의 저장된 보장기간과 약관은 변경하지 않는다. 응답의 acceptedAt·coverageFrom·coverageTo는 GMT+9 `+09:00` 일시다. 가입 성공은 201과 계약 상세 및 Location 헤더를 반환한다. 보험 API의 Location은 `/api/contracts/{id}`이며, 개발 웹 프록시는 이를 `/api/insurance/contracts/{id}`로 변환하므로 웹에서 해당 헤더 경로로 상세를 조회할 수 있다.

| 실패 상황 | 보험 API 응답 |
|---|---|
| 로그인 세션 없음 | 401 |
| 근로자 권한 없음 또는 CSRF 누락 | 403 |
| 동의 누락·입력 형식 오류 | 400 |
| 농업 정보 불일치 | 404 및 WORKER_IDENTITY_NOT_MATCHED |
| 농업 정보 중복 | 409 및 WORKER_IDENTITY_AMBIGUOUS |
| 보험 회원의 내·외국인 구분과 요청 불일치 | 409 및 NATIONALITY_TYPE_MISMATCH |
| V2 미활성 상태에서 외국인 확인 요청 | 503 및 FOREIGN_VERIFICATION_NOT_READY |
| 다른 보험 회원에 이미 연결된 농업 계정 | 409 |
| 다른 농업 계정으로 연결 변경 시도 | 409 |
| 같은 상품의 유효 계약이 이미 있음 | 409 |
| 판매 종료 또는 선택한 버전이 최신 판매 가능 버전과 달라짐 | 409 |
| 상품 버전 없음 | 404 |
| 농업 서버 인증 오류·서버 오류·통신 실패·시간 초과 | 503 및 FARM_SERVICE_UNAVAILABLE |
| 농업 서버의 성공 응답이 잘못된 JSON·필드 자료형·미지원 콘텐츠 형식이거나 필수값 누락·요청 불일치 | 502 및 INVALID_PLATFORM_RESPONSE |

기존 연결의 근로자 ID와 동의 버전이 같으면 연결을 재사용한다. 상품 가입 시에는 농업 API로 입력 정보를 다시 검증한다. 같은 회원의 동시 가입은 회원 행 잠금으로 직렬화하고, 같은 상품의 두 번째 가입을 409로 처리한다. 실패 시 전체 로컬 저장을 롤백한다. 가입 성공 응답을 받지 못하고 재시도했을 때 409가 오면 내 보험 목록에서 기존 계약을 확인할 수 있다.

`GET /api/contracts`는 본인의 계약 목록, `GET /api/contracts/{contractId}`는 본인의 계약 상세를 반환한다. 상세에는 가입 당시 약정 버전의 약관이 포함된다. 다른 회원의 계약은 404로 응답한다. 조회 시각이 보장 종료에 도달하면 상태를 EXPIRED로 표시한다.

계약 Location의 개발 프록시 회귀 검사는 저장소 루트에서 `node scripts/test_insurance_contract_proxy.mjs`로 실행한다. 별도 개발 서버나 DB 없이 임시 HTTP 서버와 두 웹의 실제 Vite 설정을 사용해, 가입 응답의 Location을 따라가 계약 JSON을 받는지 검사한다. 이 검사는 실제 농업 서버와의 가입 통합 검증과 별개다.

#### 원뱅킹 연결·보험료 직접 납부·자동출금

보험 회원과 원뱅킹 고객을 연결한 뒤, 원뱅킹에서 발급받은 `PREMIUM_PAYMENT` 계좌 동의를 보험 서버에 등록한다. 계좌 동의와 계약별 자동출금 설정은 별개다. 현재 보험료는 1~11회 각 11,600원, 마지막 회차 11,400원이며, 첫 납기는 가입 시각이고 이후 납기는 GMT+9 가입 시각을 기준으로 월별 계산한다.

| 기능 | 보험 API | 정상 응답 |
|---|---|---|
| 원뱅킹 회원 연결·조회 | POST / GET `/api/banking/member-link` | 200 |
| 납부 계좌 연결·해제 | PUT / DELETE `/api/banking/accounts/PREMIUM_PAYMENT` | 200 / 204 |
| 등록 계좌 조회 | GET `/api/banking/accounts` | 200 |
| 회차별 청구 조회·기존 계약 청구 생성 | GET / POST `/api/contracts/{contractId}/premium-bills` | 200 |
| 회차 직접 납부 | POST `/api/contracts/{contractId}/premium-payments/{installmentNumber}` | 완료 200 / 결과 확인 중 202 |
| 자동출금 설정 조회·활성화·해제 | GET / PUT / DELETE `/api/contracts/{contractId}/auto-payment` | 200 / 200 / 204 |

모두 본인 계약을 사용하는 WORKER 세션이 필요하며 POST·PUT·DELETE에는 최신 CSRF 토큰을 보낸다. 자동출금은 **설정 시각 이상인 납기의 회차부터** 적용하고, 설정 이전에 납기가 지난 미납분은 직접 납부한다. 해제 후 다시 설정하면 새 설정 시각을 적용한다. 설정을 계속 유지하는 동안 발생한 적용 대상 회차의 미납은 보장 만기 전에 자동 재시도할 수 있다. 신규 자동출금 후보·선점·활성화는 모두 `coverageTo > 현재 시각`을 요구하며, 만기와 같은 시각부터 차단한다. 만기 전에 시작한 거래의 결과 확인은 계속한다.

자동출금 설정 API 자체는 출금하지 않는다. 신규 자동출금 배치와 기존 거래 확인 배치는 기본 비활성화이며 각각 `INSURANCE_PREMIUM_AUTO_PAYMENT_ENABLED`, `INSURANCE_PREMIUM_CONFIRMATION_ENABLED`로 켠다. 기존 거래 확인은 자동출금 해제 후에도 필요하며, 조회 결과가 없으면 같은 업무 키·요청 스냅샷으로 재전송할 수 있다. `202 CONFIRMING`을 실패로 단정하거나 신규 업무 건으로 재요청하지 않는다. 동의 거절·충돌 후 거래가 조회되지 않으면 보험 서버가 원뱅킹의 `/api/internal/premium-payments/resolve`로 이전 시도를 정리한다. 기존 성공이면 그 결과를 저장하고, 이전 시도 차단과 다음 번호 발급 및 새 동의 확인이 모두 끝난 경우에만 같은 회차를 다시 납부한다. 직접 납부는 JSON 응답 형식을 매핑 조건으로 선언하여 지원하지 않는 Accept 요청을 출금 전에 406으로 거절한다.

[요청 예시·응답 상태·재시도·운영 설정·테스트 안내](insurance-api/docs/premium-payments.md)를 참고한다.

#### 직원 최종 승인과 보험금 지급

직원이 `POST /api/admin/claims/{claimId}/approve`로 최종 승인하면 승인 근거와 `insurance_payout`의 지급 대기 건을 같은 트랜잭션으로 저장한다. 이 트랜잭션이 커밋된 뒤 원뱅킹 지급을 시작한다. 별도의 지급 버튼은 사용하지 않는다. 기존 승인 요청의 평가 ID·지급 구간·예상 금액·수정 시각 대조는 유지한다.

```text
직원 최종 승인
  → 승인 근거 + 지급 대기 건 커밋
  → 수령 계좌·동의 고정 + 지급 선점 커밋
  → 원뱅킹 보험사 공용 계좌에서 회원 계좌로 이체
  → 지급 건·청구 PAID + 완료 이력 함께 저장
```

승인 API의 `204`는 최종 승인 완료를 의미한다. 원뱅킹 지급 완료 여부는 아래 조회 API로 확인한다. 승인 커밋 뒤 지급 준비·통신·결과 저장이 실패해도 이미 완료된 승인을 실패로 응답하지 않는다.

| 기능 | 보험 API | 권한·응답 |
|---|---|---|
| 수령 계좌 연결·해제 | PUT / DELETE `/api/banking/accounts/PAYOUT_RECEIVE` | 본인 WORKER 세션, 변경 시 CSRF |
| 본인 지급 상태 조회 | GET `/api/claims/{claimId}/payout` | 본인 WORKER, 200 |
| 직원 지급 상태 조회 | GET `/api/admin/claims/{claimId}/payout` | ADMIN, 200 |

지급 상태는 `READY`·`CONFIRMING`·`PAID`다. 지급 건이 없거나 본인의 청구가 아니면 조회는 `404`를 반환한다. 응답은 `Cache-Control: no-store`이며 시각은 GMT+9다. 승인 이후 평가·금액을 다시 계산하지 않으며 `insurance_payout.id`를 원뱅킹의 `claim-payout:{payoutId}` 업무 키로 사용한다. 보험료 수납과 보험금 지급에는 원뱅킹의 같은 보험사 운영 계좌를 사용한다.

`INSURANCE_PAYOUT_RECOVERY_ENABLED=true`와 `INSURANCE_WONBANK_ENABLED=true`이면 전용 배치가 이미 승인된 READY 건과 복구 시각이 된 CONFIRMING 건을 처리한다. 직원 승인 자체를 자동 실행하지 않는다. 복구는 기존 거래 조회부터 시작하고, 거래 미발견 시에도 최초 지급 ID·회원·동의·금액으로만 재전송한다. 현재 계좌 설정으로 요청을 덮어쓰지 않는다. 원뱅킹이 FAILED 거래를 반환하면 자동으로 새 지급을 만들지 않고 재확인 대상으로 유지한다.

#### 원뱅킹 거래 결과 HTTP 콜백과 수신함

금융거래 결과는 **원뱅킹 outbox → HTTP 콜백 → 보험 inbox**로 전달한다. RabbitMQ는 기상 위험지수 계산을 위한 파이썬 워커 연동에 사용하며 이 콜백 경로에는 사용하지 않는다.

보험 수신 경로는 `POST /api/internal/wonbank/transaction-events`다. 원뱅킹은 콜백 전용 Bearer 토큰과 `Idempotency-Key: eventRef`, JSON 본문을 전송한다. 보험 회원 세션·CSRF는 사용하지 않는다. 보험 → 원뱅킹 호출용 `WONBANK_INSURANCE_SERVICE_TOKEN`과 콜백 토큰은 구분한다.

검증한 이벤트를 `wonbank_callback_inbox`에 커밋한 다음 `204`를 반환한다. 같은 이벤트 ID·같은 내용은 상태와 버전을 바꾸지 않고 정상 응답하며, 같은 ID로 다른 내용이 오면 `409`다. DB 수신 저장 실패는 `503`으로 응답하여 원뱅킹 재전송 대상으로 남긴다. JSON 필드 순서와 같은 순간의 시간대 표기 차이는 동일 내용으로 비교한다.

`INSURANCE_WONBANK_CALLBACK_PROCESSING_ENABLED=true`이면 저장된 PENDING 이벤트를 별도 배치가 처리한다. 보험료·보험금의 결과 반영과 수신함 PROCESSED 변경은 같은 트랜잭션으로 커밋한다. 실패하면 전체를 롤백하고 별도 트랜잭션에서 30·60·120·240·300초 간격으로 재예약한다. 1원 입금 성공 이벤트는 입금 사실을 보관하고 처리 완료로 기록할 뿐, 인증번호 확인이나 회원·계좌 연결을 완료하지 않는다.

| 설정 | 로컬 예시·의미 |
|---|---|
| `WONBANK_API_BASE_URL` | 보험 → 원뱅킹: `http://127.0.0.1:8082`, 운영은 `http://127.0.0.1:18084` |
| `WONBANK_OUTBOX_INSURANCE_CALLBACK_URL` | 원뱅킹에 설정: `http://127.0.0.1:8080/api/internal/wonbank/transaction-events` |
| `WONBANK_OUTBOX_INSURANCE_CALLBACK_TOKEN` | 원뱅킹·보험 양쪽에 같은 콜백 전용 토큰 |
| `INSURANCE_PAYOUT_RECOVERY_ENABLED` | 승인된 지급 건 복구 배치, 기본 false |
| `INSURANCE_WONBANK_CALLBACK_PROCESSING_ENABLED` | 보험 수신함 처리 배치, 기본 false |
| `WONBANK_OUTBOX_ENABLED` | 원뱅킹의 미전달 이벤트 발행, 기본 false |

같은 운영 호스트의 보험 콜백 주소는 `http://127.0.0.1:18082/api/internal/wonbank/transaction-events`다. 보험 DB의 V32는 지급 실행 컬럼을, V33은 수신함을 추가한다. 수신 코드·마이그레이션·토큰·테스트를 먼저 확인하고 보험 수신함 처리와 지급 복구를 활성화한 다음 원뱅킹 outbox 발행을 켠다. outbox를 켜면 기존 미전달 이벤트도 전송되므로 이전 데이터와 설정도 확인한다.

최신 전체 테스트와 실제 두 서버 간 콜백 성공은 별도 확인 항목이다. 위 동작 설명만으로 운영 검증 완료를 의미하지 않는다.

#### 근무 변경 기록 주기 조회

보험 서버는 활성 농업 계정 연결을 대상으로 근로자별 변경 목록과 확정 근무 상세를 조회한다. 농업 서버에는 다음 두 API가 필요하다.

- `GET /api/internal/insurance/workers/{workerId}/work-changes?cursor=...&limit=100`
- `GET /api/internal/insurance/workers/{workerId}/work-assignments/{assignmentId}`

본인 확인과 같은 `FARM_API_BASE_URL`, `FARM_API_SERVICE_TOKEN`을 사용한다. `FARM_WORK_POLLING_ENABLED=true`로 활성화하면 **GMT+9 기준 매일 18:00에 한 회차** 실행한다. 기본값은 비활성이다. 서버 기본 시간대와 무관하게 cron `0 0 18 * * *`, 시간대 `GMT+9`를 적용하며, 기존 `FARM_WORK_POLLING_DELAY_MS` 설정은 사용하지 않는다. 서버 시작 직후의 즉시 조회는 없으며, 18시에 서버가 중단돼 있었다면 다음 실행은 다음 날 18시다.

한 회차에 유효한 연동 근로자를 순회하며 근로자별로 여러 API 페이지를 조회할 수 있다. `insurance.farm.polling.page-size`는 1~500(기본 100), `max-pages-per-worker`는 기본 10이다. 한 근로자의 페이지 한도에 도달하면 다음 근로자를 처리하고 다음 날 18시에 저장한 커서부터 계속한다. 당일 날짜로 기록을 제한하지 않으므로 이번 회차에서 읽지 못한 변경(18시 이후 발생한 기록 포함)도 다음 회차에 이어서 가져온다.

최초 요청은 커서를 생략한다. 변경 기록은 `platform_work_event`에 `changeId + sourceVersion` 단위로 저장하며 원본 변경 JSON과 확정 근무 JSON을 보관한다. 사유 보완으로 버전이 바뀌면 별도 기록으로 저장한다. 전날 취소, 농장 사정, 조기 종료도 수집한다. 시각 컬럼은 UTC로 변환하고 원본 JSON에는 시간대 오프셋을 유지한다.

농업 확정 근무 상세의 약정 좌표는 다음 필드로 수신한다. 주소·좌표는 농업 플랫폼에서 확정한 약정 정보이며, 보험 서버는 지도 API를 호출해 다시 계산하지 않는다.

| 필드 | JSON 타입 | 유효 범위 |
| --- | --- | --- |
| `agreedLatitude` | 숫자 또는 null | -90 이상 90 이하 |
| `agreedLongitude` | 숫자 또는 null | -180 이상 180 이하 |

좌표는 `BigDecimal`로 받고, 문자열·빈 문자열·불리언·배열·객체는 좌표로 변환하지 않는다. 위도·경도 중 하나만 있거나 범위를 벗어나면 `INVALID_PLATFORM_RESPONSE`로 해당 페이지를 실패시키고 커서를 유지한다. 기존 API·약정과의 호환을 위해 두 필드가 모두 생략되거나 null인 응답도 허용한다. 유효한 0은 누락값으로 취급하지 않는다.

수신 좌표는 기존 `platform_work_event.work_snapshot` JSON에 저장하고 최초 접수의 `claim_case.work_snapshot`에도 보관한다. 보상 상세 API의 `work`에서 이 약정 좌표를 조회할 수 있으며 좌표용 DB 컬럼은 추가하지 않는다. 기존 스냅샷에 좌표가 없으면 그대로 보존하고 수집·접수를 계속한다. 현재 공고 좌표로 보완하거나 0으로 대체하지 않으며, 후속 변경 버전도 기존 접수의 최초 좌표를 덮어쓰지 않는다. 관측소 선정에 전달할 약정 데이터에는 좌표를 제공하되, 좌표가 없는 경우에는 미확보로 구분할 수 있도록 null을 유지한다. 관측소 기준정보·거리 계산·접수별 선정 저장은 [접수별 관측소 선정](insurance-api/docs/claim-weather-station.md)을 따른다.

페이지의 모든 상세 조회와 기록 저장이 성공해야 `platform_work_cursor`의 근로자별 커서도 함께 커밋한다. 실패하면 해당 페이지 전체를 롤백하고 다음 날 18시에 마지막 성공 커서로 재시도한다. 실패한 근로자 이후의 다른 근로자는 계속 처리한다. 인증 오류와 잘못된 커서도 저장 위치를 유지하며 로그를 남기므로 농업 서버의 설정·응답을 수정한 뒤 다음 정기 실행에서 재시도할 수 있다.

동일 근로자의 동시 조회는 활성 연결 행의 DB 잠금으로 직렬화한다. 동의 갱신 시에도 근로자별 커서를 이어서 사용한다. 같은 ID·버전에 서로 다른 내용이 오면 처리를 실패시켜 커서 전진을 막는다. 수집된 기록은 이후 보상 접수 기능에서 사용한다.

V4 이전 원본 JSON이 없는 이벤트도 기존 컬럼의 변경 유형·사유·상세 설명·발생 시각·수정 시각을 비교한다. 시각은 UTC 및 마이크로초 정밀도로 비교하며 충돌하면 해당 페이지를 롤백한다. 기존 컬럼에 없는 `recordedAt`·`weatherReasonCode`는 미확인으로 취급하며 `source_payload`를 NULL로 유지한다.

#### 자동 보상 접수와 내 보상 조회

보험 서버는 수집된 근무 변경 기록에서 자동 접수 조건을 확인한다. `CANCELLED`·`WEATHER`인 기록 중 **약정 작업지 기준 근무 전날 00:00부터 예정 근무 시작 직전까지** 발생한 취소를 대상으로 한다. 신규 업무 시간대는 `GMT+9`다. 예를 들어 11월 25일 08:00 근무라면 11월 24일 00:00은 포함하고 11월 25일 08:00은 제외한다. 직전 24시간으로 제한하지 않으며, 실제 취소 발생 시각으로 판단하므로 매일 18시 수집 시점이나 지연 수신에 따라 허용 기간이 바뀌지 않는다. 이틀 전 취소·시작 시각 이후 취소는 `OUTSIDE_CANCELLATION_WINDOW`, 농장 사정·기타 사유·조기 종료는 각각의 제외 결과를 기록한다.

V6는 이전 시간 조건으로 `NOT_SAME_DAY_BEFORE_START` 처리한 이벤트를 판정 대기 상태로 되돌린다. 다음 자동 접수 실행에서 새 기준으로 다시 확인하며, 전날 취소 외에 이전에 같은 코드로 제외했던 기록도 함께 재판정한다. 기존 접수·심사·지급 상태와 최초 근거·이력·원본 JSON·수집 커서는 변경하지 않는다. 시간 조건 외의 사유로 제외된 기록도 유지한다.

취소 발생 시각에 보장 중인 계약을 조회하며 보장 시작은 포함하고 종료는 제외한다. `ACTIVE` 또는 `EXPIRED` 계약을 확인하므로 계약 만료 후 늦게 수신된 기록도 취소 당시 보장 기간으로 접수할 수 있다. 상품별 상세 보장 조건과 기상 기준은 후속 산정 단계에서 확인한다. 적용 계약이 여러 개면 계약마다 보상 건을 생성한다.

V5는 `platform_work_event`에 `intake_processed_at`, `intake_result`, `intake_next_attempt_at`과 조회 인덱스를 추가한다. 기존 기록도 처리 대상에 포함한다. 자동 접수는 `CLAIM_INTAKE_ENABLED` 기본값 `true`, `CLAIM_INTAKE_DELAY_MS` 기본값 `60000`으로 실행한다. 최초 실행도 이 시간이 지난 뒤 시작하며, 한 회차에 처리 시각이 도래한 최대 100건을 다음 시도 시각·ID 순으로 처리한다.

각 이벤트의 처리 결과, `claim_case`, 최초 `claim_history`를 같은 트랜잭션으로 저장한다. 저장이나 원본 확인에 실패하면 롤백하고 1분 후 재시도하도록 기록한다. 다른 이벤트는 계속 처리한다. 연결 및 계약 행 잠금과 기존 계약·근무 고유 제약으로 중복 접수를 방지한다. 동의 갱신 후에도 같은 회원·농업 근로자의 활성 연결을 확인하며, 다른 회원으로 재연결된 과거 원본은 신규 접수에서 제외한다.

신규 건은 `opened_via=AUTO`, `status=REVIEWING`으로 생성한다. 기존 자동·수동 접수 건이나 보완 버전이 있으면 기존 보상 건의 상태와 최초 접수 근거를 보관한다. 새 버전은 근무 변경 수집 이력에 남는다. 확정 근무 조건인 `work_snapshot`이 NULL인 기존 이벤트는 농업 상세 API로 검증한 뒤 근무 조건을 함께 보관한다.

| 기능 | 로컬 웹 경로 | 보험 API 경로 |
|---|---|---|
| 내 보상 목록 | GET /api/insurance/claims | GET /api/claims |
| 내 보상 상세 | GET /api/insurance/claims/{claimId} | GET /api/claims/{claimId} |

관리자의 전체 접수 목록·상세·처리 이력 조회와 페이지 규격은 [관리자 접수 조회 API](insurance-api/docs/admin-claim-query.md)를 참고한다.

`admin-web`의 기본 보상 접수 화면은 이 API로 목록·상세·이력을 조회한다. 로그인 화면 없이 기존 ADMIN 세션을 확인하며,
권한이 없으면 접근 재확인을 안내한다. 확정 퍼블리싱 화면은 기본 주소에서 계약·고객·보상·기상 자료를 실제 API로 조회한다. 이전 `?preview=1` 링크는 해당 파라미터만 제거하고 같은 화면을 연다. 실행·테스트·세션 준비 범위는 [관리자 웹 안내](admin-web/README.md)를 참고한다.

세션으로 로그인한 근로자 본인의 내역을 제공한다. 목록은 최신 ID 순 배열이며 결과가 없으면 빈 배열이다. 상세는 `claim`에 계약·상품명·근무 ID·상태·접수 경로·시각, `intakeSource`에 최초 접수 원본 변경·사유·발생 시각, `work`에 확정 근무 JSON을 반환한다. 다른 회원의 상세는 404, 잘못된 ID는 400, 미로그인은 401, 관리자 계정은 403으로 응답한다. 보상 건과 약정의 응답 일시는 GMT+9 `+09:00`이다. DB의 UTC 시각·약정 원문은 유지하며 응답용 약정 객체의 알려진 일시 필드만 변환한다. 약정 날짜·작업지 시간대는 원래 합의한 메타데이터를 보존한다.

고객 상세는 `weatherStation`에 저장된 선정 관측소를 함께 반환한다. 미선정은 명시적인 `null`이다.
본인 접수 소유권을 먼저 확인하며 GET으로 관측소를 새로 선정하거나 농업·기상 API를 호출하지 않는다.
목록·상세의 성공 응답은 `Cache-Control: no-store`다.

보험 웹의 청구현황과 홈 진행 중 건수는 이 목록을 사용한다. `REVIEWING`·`APPROVED`를 진행 중으로 세고,
`PAID`·`REJECTED`와 미지원 상태를 분리한다. 회원·화면 전환 후 재조회하며 브라우저 모의 청구를 사용하지 않는다.
상세는 선택 시 조회하고 위험지수·지급액은 API가 제공할 때까지 확인 대기로 표시한다.
직접 접수·보완 제출의 모의 저장을 제거했으며 직접 접수 화면은 준비 안내만 제공한다.

개발 웹 경로 검증은 기존 `node scripts/test_insurance_contract_proxy.mjs`에 보상 목록·상세 검사를 추가했다.

#### 확정 작업군 수신·저장·조회

농업 확정 근무 API의 `agreedWorkGroupId`를 다음 6개 문자열 중 하나로 받는다.

`OPEN_FIELD_HARVEST`, `OPEN_FIELD_TRANSPLANTING`, `OPEN_FIELD_PESTICIDE_SPRAYING`,
`FACILITY_HARVEST`, `FACILITY_TRANSPLANTING`, `FACILITY_PESTICIDE_SPRAYING`

- 공통 `WorkGroupId` enum으로 수신하며 숫자 enum 순번·빈 문자열·공백·잘못된 대소문자·허용값 외 문자열·배열·객체는 거부한다. 농업 응답 오류는 기존 `502 INVALID_PLATFORM_RESPONSE`로 처리하고 해당 페이지 저장·커서 이동을 롤백한다.
- 기존 약정은 필드 누락 또는 JSON `null`을 허용한다. `agreedCropCode`, `agreedWorkTypeCode`에서 작업군을 추론하지 않는다.
- 수신한 값은 기존 경로를 따라 `platform_work_event.work_snapshot`에, 최초 접수 시 `claim_case.work_snapshot`에 JSON으로 보관한다. 별도 컬럼·DB 마이그레이션은 추가하지 않는다.
- 고객 `GET /api/claims/{claimId}`와 관리자 `GET /api/admin/claims/{claimId}` 상세 응답의 `work.agreedWorkGroupId`에 저장값을 제공한다. 작업군이 없는 과거 기록은 응답에서 명시적 `null`이며, 저장된 JSON은 수정하지 않는다.
- 같은 변경 ID·버전의 중복 수신이나 이후 변경 버전은 기존 접수의 최초 작업군을 덮어쓰지 않는다. 작업군이 없다는 이유로 접수를 제외하지 않는다.
- 모델 요청·RabbitMQ 전송·분석 대기 상태 관리는 이번 범위에 포함하지 않는다. 이후 모델 요청을 만들 때 스냅샷의 작업군을 `work_group_id`로 전달하고, 값이 없는 접수는 임의 작업군으로 요청하지 않는 기준을 적용한다.

관련 회귀 검증은 보험 모듈에서 `./gradlew test --tests '*FarmWorkClientTests' --tests '*ClaimIntakeTests' --tests '*AdminClaimQueryTests' --tests '*WorkChangePollingTests' --tests '*ClaimWorkResponseTimeTests'`로 실행한다. HTTP 응답은 모의 처리하며 통합 테스트는 아래의 격리 MySQL 설정을 사용한다.

#### 보험 API 테스트 환경

보험 API의 공유 테스트 지원 코드는 테스트 JVM 안에서 MySQL 8.4 Testcontainers 인스턴스를 재사용하고, Spring 컨텍스트별 `insurance_test_<임의 UUID>` 스키마로 데이터를 격리한다. Docker가 실행 중이어야 하며, 기존 로컬 MySQL 주소·계정 대신 임시 컨테이너의 접속 정보를 적용한다. 테스트를 위해 개발 MySQL에 스키마 생성 권한을 추가하거나 실제 RabbitMQ 비밀번호를 공유할 필요는 없다. RabbitMQ 수신 통합 테스트는 별도 테스트 컨테이너를 사용하며 Python 워커를 실행할 필요가 없다. 테스트 종료 시 임시 컨테이너 정리를 따르므로, 이전 방식으로 개발 MySQL에 남은 테스트 스키마는 별도로 정리한다. 보험 모듈의 전체 검증은 `./gradlew clean test`로 실행한다.

상품의 UTC 판매 시각은 Hibernate의 Java Time 직접 매핑으로 전달한다. 조회 시각은 DB DATETIME(6)에 맞춰 마이크로초 단위로 잘라 사용한다. 상품 ID는 0을 제외한 양의 10진 정수 표기를 허용한다. 상태 비교는 대소문자·악센트·후행 공백을 구분해 정확한 `ACTIVE`만 공개한다.

#### 로컬 보험 인증 API

사용자 웹(5173)과 관리자 웹(5174)에서는 보험 인증 요청에 상대 경로 `/api/insurance/auth/`를 사용한다. Vite 개발 서버가 이 경로를 보험 API의 `http://127.0.0.1:8080/api/auth/`로 전달한다. 운영 환경에서 웹과 API를 같은 출처로 제공할 때는 해당 환경에 설정된 보험 인증 경로를 사용한다.

1. `GET /api/insurance/auth/csrf` 응답의 `headerName`과 `token`을 이후 POST 요청 헤더에 넣는다.
2. `POST /api/insurance/auth/signup`에는 `loginId`, `name`, `password`를 JSON으로 보낸다.
3. `POST /api/insurance/auth/login`에는 `Content-Type: application/json`과 CSRF 헤더를 넣고 `loginId`와 `password` 문자열을 JSON 본문(`JSON.stringify({ loginId, password })`)으로 보낸다. 로그인 URL에는 쿼리 문자열을 붙이지 않는다.
4. 로그인 후 `GET /api/insurance/auth/me`로 세션의 회원을 확인한다. 다시 POST 할 때는 새 CSRF 토큰을 사용한다.

브라우저 스모크 테스트는 위 세 서버를 실행한 상태에서 저장소 루트에서 실행한다. 테스트가 두 웹에서 각각 시연용 보험 계정을 생성하므로 로컬 개발 DB를 사용한다.

```bash
python -m pip install playwright
python -m playwright install chromium
python scripts/test_insurance_auth_browser.py
```

`worker/`에는 Python 기상 분석 코드와 로컬 데이터가 있다. STEP03 실행 코드는 `worker/code/step03/`에 있으며, [기상 분석 안내](worker/docs/weather_analysis.md)와 [STEP03 사용법](worker/docs/step03/README.md)을 참고한다.

STEP07의 현재 성능·사유별 진단·연간 보험금·통합 보험료는 [문서 안내](worker/docs/step07/README.md)에서 구분해 읽는다. [상세 과거 보고서](worker/docs/step07/FINAL_REPORT.md)와 [2020~2025년·12개 관측소 3개월 통합표](worker/docs/step07/COMMON_COHORT_TABLES.md)는 과거 검증 근거로 보존한다. [10년 전체 유효 표본의 과거 가격 분석](worker/docs/step07/TEN_YEAR_PRICING.md)도 별도 보존했다. [실행 안내](worker/code/step07/README.md)의 고정 입력으로 같은 결과를 재현할 수 있다. 실제 취소·손실 검증이나 판매 요율의 운영 반영을 뜻하지 않는다.

Step06의 입력·경계 출처·20/40/70 지급표·계산·실행·검증은 [통합 지급 기준 문서](worker/docs/step06/FINAL_POLICY.md) 한 곳에서 관리한다. [Step07 문서 안내](worker/docs/step07/README.md)는 별도다. 60일 금액표는 과거 연구이며 현재는 연간 기획과 날짜별 약정 작업군·취소 사유에 따라 해석한다.

## **종료와 문제 해결**

- **개발 종료** — 웹·API 터미널에서는 `Ctrl+C`, 저장소 루트에서는 `docker compose stop`을 사용한다. 다음 실행은 `docker compose up -d --wait`로 시작하며 로컬 데이터는 볼륨에 유지된다.
- **MySQL 포트 충돌** — 루트 `.env`의 `MYSQL_PORT=3307`처럼 비어 있는 포트를 지정하고 `docker compose up -d --wait`를 다시 실행한 뒤 두 API를 재시작한다. 컨테이너 내부 포트는 3306이다.
- **MySQL 인증 오류(1045)** — `MYSQL_PASSWORD`가 기존 볼륨의 `wonday` 계정 비밀번호와 같은지 확인한다. 이미 초기화한 볼륨에서는 `.env`의 값을 바꿔도 DB 계정 비밀번호가 자동 변경되지 않는다.
- **웹 포트 충돌** — 두 웹은 지정된 포트가 사용 중이면 오류를 표시한다. 이전에 띄운 같은 앱의 터미널을 종료한 뒤 다시 실행한다.


### 관리자 고객 관리 조회

기존 ADMIN 세션으로 보험 근로자 회원(WORKER)을 조회한다. 화면은 `admin-web/#customers`이며 관리자 로그인 화면은 추가하지 않는다.

| API | 조회 내용 |
| --- | --- |
| `GET /api/admin/customers?name=김&memberId=3&limit=20&beforeId=10` | 이름 부분 일치·회원 ID 교집합 검색, ID 내림차순 고객 목록 |
| `GET /api/admin/customers/{memberId}` | 고객 기본 정보·마스킹 연락처·농업 계정 연결·동의 상태 |
| `GET /api/admin/customers/{memberId}/contracts?limit=20&beforeId=42` | 해당 고객의 현재·과거 가입 계약 |
| `GET /api/admin/claims?memberId={memberId}&limit=20&beforeId=101` | 기존 관리자 접수 API로 해당 고객 접수 조회 |

- 웹에서는 `/api/insurance/admin/...` 경로를 사용하며 Vite가 보험 서버 경로로 변환한다.
- 페이지 응답: `{items, hasMore, nextBeforeId}`. `limit` 기본 20, 허용 1~100. `hasMore=true`이면 같은 조건과 `beforeId=nextBeforeId`로 다음 페이지를 조회한다. 표시 건수는 불러온 개수이며 전체 집계가 아니다.
- 이름은 앞뒤 공백 제거, 최대 100자, 부분 일치다. `%`·`_`도 일반 문자로 취급하며 빈 이름은 전체 조회다. `memberId`·`beforeId`는 양의 64비트 정수다.
- 고객 항목: `{id, name, nationalityType, phoneMasked}`. 국적·연락처 미확보는 `null`; 연락처 예시는 `***-****-5678`이다. 관리자 계정은 고객 대상에서 제외한다.
- 상세: `{customer, platformLink:{linked, consentRequired, consentVersion, consentedAt}}`. 현재 철회되지 않은 유효 연결만 표시하고 계정 연결이나 동의를 생성·갱신하지 않는다.
- 계약 항목: `{id, memberId, productVersionId, productName, productVersionNo, status, acceptedAt, coverageFrom, coverageTo}`. 저장된 ACTIVE 계약의 시작 예정은 PENDING, 종료 시각부터 EXPIRED로 표시하며 DB 상태는 고치지 않는다. 과거·해지 계약도 조회한다.
- 일시 응답은 GMT+9, DB·서버 내부 UTC 유지. 모든 성공·고정 오류 응답은 `Cache-Control: no-store`다.
- 실패: 미인증 401, 관리자 권한 없음 403, 잘못된 ID 400 `INVALID_CUSTOMER_ID`, 필터·페이지 형식/범위 오류 400 `INVALID_CUSTOMER_QUERY`, 미존재·관리자 대상 404 `CUSTOMER_NOT_FOUND`. 오류 DTO는 `{code, message}`이며 401·403은 HTTP 상태로 처리한다.
- 필터 조회와 상세·계약 조회마다 현재 DB의 관리자 역할을 재확인한다. 식별번호·암호문·로그인 정보는 projection에 포함하지 않고 원래 전화번호는 응답하지 않는다. 새 테이블·마이그레이션·외부 농업 API 호출은 없다.
- 검증: 보험 모듈 `./gradlew test --tests '*AdminCustomerQueryTests' --tests '*AdminClaimQueryTests'`, 관리자 웹 `npm test`, 저장소 루트 `node scripts/test_insurance_contract_proxy.mjs`. 서버 테스트는 위 격리 MySQL 설정을 사용한다.


### 관리자 전체 계약 조회

기존 ADMIN 세션으로 `GET /api/admin/contracts`, `GET /api/admin/contracts/{contractId}`를 조회한다. 관리자 웹 경로는 `/#contracts`, API 프록시는 `/api/insurance/admin/contracts`다.

- 목록 조건: `name`(고객 이름 부분 일치, 최대 100자), `memberId`, `contractId`, `status`, `beforeId`, `limit`(기본 20, 1~100). 빈 이름은 전체이며 `%`·`_`는 일반 문자다. ID는 양의 64비트 정수, 상태는 영문 대문자·숫자·밑줄의 1~32자 코드다. 여러 조건은 교집합으로 적용한다.
- 목록 `{items,hasMore,nextBeforeId}`는 계약 ID 내림차순이다. 더보기는 같은 조건과 `beforeId=nextBeforeId`를 전달한다. 표시 건수는 불러온 행 수다.
- 계약 항목: `{id,memberId,memberName,productVersionId,productCode,productName,productVersionNo,status,acceptedAt,coverageFrom,coverageTo}`. 상세는 `{contract,termsText}`이며 가입한 버전의 약관만 반환한다. 약관은 목록에 싣지 않는다.
- ACTIVE 저장 상태는 현재 시각과 비교해 시작 전 PENDING, 보장 종료 시각부터 EXPIRED로 응답한다. 상태 검색도 같은 계산을 적용하며 DB 상태는 수정하지 않는다. 시각 응답은 GMT+9, 내부·DB UTC 유지다.
- 기존 `GET /api/admin/claims`에 선택 조건 `contractId`를 추가했다. 고객과 계약을 함께 지정해 해당 계약의 접수만 조회하며 기존 호출은 동일하게 동작한다.
- 실패: 미인증 401, 현재 DB 관리자 권한 없음 403, 잘못된 계약 ID 400 `INVALID_CONTRACT_ID`, 검색·페이지 형식/범위 오류 400 `INVALID_CONTRACT_QUERY`, 없는 계약 404 `CONTRACT_NOT_FOUND`. 고정 오류 DTO는 `{code,message}`다. 보상 API의 잘못된 계약 필터는 기존 `INVALID_CLAIM_QUERY`를 사용한다.
- 계약 조회는 JPA projection·읽기 전용 트랜잭션·`Cache-Control: no-store`를 사용한다. 식별번호·암호문·연락처·로그인 정보는 계약 응답에 포함하지 않는다. 새 DB 테이블·마이그레이션·가입/해지/지급 처리는 없다.
- 검증: 보험 모듈 `./gradlew test --tests '*AdminContractQueryTests' --tests '*AdminCustomerQueryTests' --tests '*AdminClaimQueryTests'`, 관리자 웹 `npm test`, 저장소 루트 `node scripts/test_insurance_contract_proxy.mjs`.


### 관리자 대시보드 집계

`GET /api/admin/dashboard?days=7`은 기존 ADMIN 세션과 현재 DB 역할을 확인해 전체 현황을 읽는다. `days`는 기본 7이며 7·14만 허용한다. 웹 경로는 `/#dashboard`, Vite 프록시는 `/api/insurance/admin/dashboard`다.

- 응답: `{generatedAt,timezone,days,fromDate,toDate,customerCount,contracts,claims,dailyClaims,recentClaims}`.
- `customerCount`: WORKER 회원 전체 수. `contracts`·`claims`: `{total,byStatus:[{status,count}]}`. 계약은 기존 관리자 계약 목록의 현재 시각 상태 기준, 접수는 관리자 보상 목록과 동일한 소유·근무 연결 검사로 집계한다. 상태 코드를 임의 승인·지급 단계로 바꾸지 않는다.
- `dailyClaims`: `{date,count}` 배열. GMT+9 기준 오늘을 포함한 7일·14일 전체 날짜를 오름차순으로 반환하며 빈 날짜는 0이다. UTC 저장 시각을 GMT+9로 변환해 묶고 시작일 00:00은 포함, 마지막 날 다음 날 00:00은 제외한다. DB 세션 시간대·시간대 테이블에 의존하지 않는다.
- `recentClaims`: 기존 관리자 접수 요약 DTO 최대 10건, 등록 ID 내림차순. 전체 접수 수와 별개다. 고객·계약·접수 링크는 실제 상세로 연결한다.
- `generatedAt`은 GMT+9 응답 생성 기준 시각이다. read-only REPEATABLE_READ 트랜잭션에서 집계와 최근 행을 읽어 동일 읽기 스냅샷을 사용하며 DB 상태를 변경하지 않는다. 테이블·마이그레이션·외부 API 호출은 추가하지 않는다.
- 잘못된 기간은 400 `{code:"INVALID_DASHBOARD_QUERY",message:...}`, 미인증은 401, 관리자 권한 없음은 403이다. 성공·고정 오류 응답은 `Cache-Control: no-store`다.
- 프론트는 합계·상태 중복·일자 연속성·GMT+9 기준 날짜·최근 접수 ID 순서를 검증한다. 집계 실패를 0으로 처리하지 않으며 이동·기간 변경 취소, 15초 제한, 401·403 우선 처리를 적용한다.
- 검증: 보험 모듈 `./gradlew test --tests '*AdminDashboardQueryTests' --tests '*AdminContractQueryTests' --tests '*AdminCustomerQueryTests' --tests '*AdminClaimQueryTests'`, 관리자 웹 `npm test`, 루트 `node scripts/test_insurance_contract_proxy.mjs`.

최종 AI1·AI2는 동결 ECOD다. 이전 IF 금액·성능은 현재 결과로 사용하지 않는다. [새 기상자료 계산 안내](worker/docs/step07/NEW_WEATHER_INPUT.md)는 전처리 특성 입력과 계산 범위를 설명한다.

### 관리자 기상 운영 화면 연결

관리자 웹의 `/#weather`, `/#weather/{작업ID}`, `/#stations`는 기존 ADMIN 세션으로 보험 서버의 수집 작업·시도·원본 메타데이터·관측소를 조회한다. 기존 API·DB 스키마 변경은 없다.

- 목록: `GET /api/admin/weather/collection-jobs?state=FAILED&stationCode=477802A001&date=2026-11-30&limit=20&beforeId=302`. 필터는 선택이며 ID 커서 페이지를 사용한다. 표시 건수는 불러온 작업 수이고 전체 수집률·결측률을 계산하지 않는다.
- 상세·시도: `GET /api/admin/weather/collection-jobs/{id}`, `GET /api/admin/weather/collection-jobs/{id}/attempts?limit=20&beforeId=...`. 요청 실패를 정상 빈 결과로 바꾸지 않고 목록·시도 다음 페이지 실패 시 기존 자료·커서를 보존한다.
- 마지막 저장 원본은 `GET /api/admin/weather/collections/{lastCollectionId}`의 collection 메타데이터만 사용한다. 원본 ID·관측소·관측일을 검증하고 XML pages와 추가 필드는 화면 상태에 보존하지 않는다. 이전 성공의 원본이 남을 수 있으므로 현재 시도 성공으로 간주하지 않는다.
- 관측소: `GET /api/weather/stations`의 고정 기준정보를 조회·검색하며 편집·동기화하지 않는다. 기준정보 조회 실패는 수집 작업 조회와 구분해 복구한다.
- 재시도: 사용자가 확인한 뒤 `POST /api/admin/weather/collection-jobs/{id}/retry`. 현재 관리자 ID를 CSRF 조회 전후로 확인하고 CSRF 토큰·UUID 요청 키를 보낸다. 자동 수집 배치는 화면에서 실행하지 않는다.
- 신규 수집: `/#weather`에서 서버 관측소 1곳·GMT+9 기준 오늘 또는 과거 날짜를 선택하고 실행을 확인하면 `POST /api/admin/weather/collections`에 `{stationCode,date}`와 CSRF·UUID 요청 키를 보낸다. 미확인 요청은 관리자별 앱 메모리에 대상·키를 함께 보존하며 같은 요청으로만 재전송한다. 오류의 작업 ID는 요청 대상과 대조하고, 저장 실패는 해당 시도의 종료 이력을 확인해야 확정한다. 수집 시작 이후 조회 조건 편집·제출이 없을 때만 해당 대상 목록으로 자동 전환하고, 변경이 있으면 최신 입력·목록을 유지하며 결과의 별도 버튼으로 이동한다. 백엔드·DB 스키마 변경은 없다.
- 요청 키는 관리자별 앱 메모리에 관측소·관측일·작업 ID와 함께 유지한다. 같은 대상의 미확인 재시도가 있으면 신규 수집 대신 기존 상세의 동일 키 확인으로 안내하며 다른 대상은 허용한다. 중복 클릭을 막고, 자기 요청이 진행 중이면 키를 유지한다. 401·403이면 화면 자료를 숨기되 이미 POST를 시작한 미확인 요청은 해당 관리자에게 보존한다. 최초 POST 전 사전 인증에서 거부된 요청만 폐기한다. 접근 복구 후에도 같은 키로 결과를 확인하며, 확정된 실패 뒤 새 시도는 다시 확인한다.
- 저장 실패 응답은 해당 작업·시도 ID의 종료 이력을 확인해야 확정한다. 진행 중·누락·조회 실패이면 요청 키를 유지하고, 새 요청 시작 시 같은 작업의 이전 결과 안내를 제거한다.
- 재시도는 서버 `retryable` 판단을 따른다. SUCCEEDED와 정상 RUNNING에는 새 시도를 제공하지 않고 FAILED·만료 RUNNING에서 복구한다. 화면 이동으로 전송을 취소해도 서버 작업이 중단됐다고 간주하지 않는다. 늦은 응답으로 다른 화면·입력을 변경하지 않는다.
- 원본 RECEIVED/EMPTY와 작업 SUCCEEDED/FAILED를 구분한다. 수집 성공은 분석 완료·결측 해소·모델 입력 적격성을 뜻하지 않는다. UI는 허용된 오류 코드만 고정 문구로 안내하며 원격 오류 원문을 표시하지 않는다.
- 검증: 관리자 웹 `npm test`, `npm run build`, `npm run lint`, 루트 `node scripts/test_insurance_contract_proxy.mjs`. 모의 응답·jsdom과 실제 Vite 프록시 기준이며 운영 기상 API·실제 재시도는 별도 검증이다.

### 로그인 없는 공개 관리자 접속

- 팀 합의에 따라 관리자 사이트는 **기본적으로 로그인 입력 없이 실제 관리자 기능**을 제공한다. 추가 관리자 아이디·비밀번호 환경 설정이나 DB 수동 등록이 필요 없다. 배포된 보험 서버가 연결한 DB에 최초 방문 시 공용 ADMIN을 자동 생성한다.
- 공개 주소를 아는 방문자도 실제 고객·계약·접수 조회와 이미 구현된 관측소 선정·기상 수집·재시도를 사용할 수 있다. 이는 공개 프로젝트 운영 정책이며 개별 운영자 인증·접근 통제를 제공하지 않는다. 승인·지급 등 기존 시연 기능을 새 실제 기능으로 바꾸는 작업은 아니다.
- 화면의 `GET /api/auth/me` 확인 → `GET /api/auth/admin-demo-session`의 `publicAdmin:true` 확인 → CSRF 조회 → 동일 경로 POST → `/auth/me` 재확인이 자동 실행된다. 기존 경로를 유지하며 별도 로그인 페이지·접속창·비밀번호 입력은 없다. 세션 발급만으로 기상 수집을 실행하지는 않는다.
- 공용 계정 `__wonday_public_admin__`은 비밀번호 로그인 불가능한 내부 표식으로 저장하고 UNIQUE 키로 원자적으로 생성·재사용한다. 일반 가입에서는 실제 DB 콜레이션으로 예약 ID를 차단한다. 기존 계정과 충돌하면 행을 덮어쓰거나 승격하지 않고 세션 준비를 503으로 실패시킨다. 기존 일반 회원 세션을 공용 관리자 세션으로 바꿔도 회원의 DB 역할·비밀번호는 유지한다.
- 세션 ID·CSRF를 교체하고 서버 쿠키로 인증을 유지한다. 브라우저 저장소에 자격증명을 저장하지 않는다. 동시 준비는 합치고 실패 시 실제 자료를 임의 생성하지 않으며 화면의 접근 재확인으로 재시도한다. 같은 계정의 미확인 기상 요청 키는 기존 메모리 상태에서 유지한다.
- 공개 접근을 끄려면 `INSURANCE_ADMIN_PUBLIC_ENABLED=false`를 적용한다. 기존 공용 관리자 세션도 보호된 요청에서 폐기하고 현재 DB 권한 검사에서 차단한다. 별도 일반 ADMIN 세션과 기존 근로자 로그인은 유지한다. 기본 true이므로 이번 공개 운영에는 추가 배포 설정이 필요 없다. DB 스키마 변경은 없다.
- 검증: 보험 모듈 `./gradlew test --tests '*PublicAdminSessionTests' --tests '*AdminDemo*' --tests '*MemberAuthApiTests' bootJar`, 관리자 웹 `npm test`, `npm run build`, `npm run lint`, 루트 `node scripts/test_insurance_contract_proxy.mjs`.

### 공개 관리자 모드를 끈 경우의 접근 처리

- 실제 ADMIN 세션은 실제 자료를 조회한다. 공개 관리자 모드를 끄면 익명 방문자의 조회는 거부되며 화면에 접근 오류를 표시한다. 이전 `?preview=1` 링크도 기본 주소로 정리하며 관리자 세션 확인과 실제 조회를 동일하게 적용한다.
- 서버 시연 세션은 기본 비활성이다. 선택적으로 합성 시연 환경에서 활성화해도 역할은 `DEMO_ADMIN`이며 운영 고객·계약·접수 조회, 관측소 선정, 기상 수집·재시도는 서버에서 거부한다. Origin은 인증 수단으로 취급하지 않는다.
- `INSURANCE_ADMIN_DEMO_ENABLED=false`이면 이미 발급한 시연 세션을 보호 요청에서 폐기하고 기존 일반 ADMIN 세션은 유지한다. 이전 버전의 예약 시연 계정에 남은 ADMIN 세션도 차단한다.
- `__wonday_demo_admin__`과 DB UNIQUE 비교상 같은 로그인 ID는 가입 단계에서 예약한다. 실제 `member.login_id` 문자셋·콜레이션을 사용해 대소문자·악센트·패딩의 비교 차이를 반영한다. 기존 충돌 회원을 덮어쓰거나 승격하지 않는다. DB 스키마 변경은 없다.
- 선택적 시연 세션은 세션 ID·CSRF를 회전하고 서버 쿠키로 유지한다. 브라우저 저장소에는 자격증명을 남기지 않으며 동시 준비는 한 번으로 합친다. 공개 시안은 기본 설정에서 서버 시연 세션도 발급하지 않는다.
- 서버 검증: `AdminDemoSessionTests`, `AdminDemoDisabledTests`, `AdminDemoRevocationTests`, `AdminDemoAccountServiceTests`, `AdminDemoDatabaseTests`. DB 테스트는 `insurance_test_admin_demo_<UUID>`만 사용한다.


## Redis 세션 저장소

세 API는 Spring Session으로 Redis에 로그인 세션을 저장한다. 농업·보험·원뱅킹은 각각
`wonday:session:farm`, `wonday:session:insurance`, `wonday:session:wonbank` namespace와
`FARMSESSION`, `INSURANCESESSION`, `WONBANKSESSION` 쿠키를 사용한다.
같은 서비스 A/B는 공유하고 서비스 간 로그인은 독립적이다.

`.env.example`을 참고해 로컬 `.env`에 생성한 Redis 비밀번호를 설정하고 `docker compose -f compose.yaml -f compose.local.yaml up -d --wait`로 실행한다.
Redis 준비 없이 새 API를 배포하지 않는다. 서버 담당자의 사전 준비·환경변수·배포/복구 순서는
[Redis 세션 배포 인계서](docs/deployment/redis-sessions.md)를 따른다.
CI는 기존 테스트와 별도로 실제 실행 JAR A/B의 Redis 저장·공유·분리·로그아웃·만료와 은행 SSE를 검사한다.
