# Redis 세션 저장소 — 서버 담당자 배포 인계서

이 변경은 농업·보험·원뱅킹의 로그인 세션을 서버 메모리 대신 Redis 한 대에 저장한다.
같은 서비스의 여러 인스턴스는 세션을 공유하고, 플랫폼 간 로그인은 계속 분리한다.
로그인 제한·조회 캐시·분산 락·SSO를 추가하는 작업은 아니다. DB 마이그레이션/수동 SQL은 없다.

**배포 순서는 Redis 준비 → 세 API 환경 설정 → 연결 확인 → main 반영/기존 CD → 브라우저 확인이다.**
새 의존성으로 Redis 세션이 기본 활성화되므로, 서버 준비 전에 main에 병합하면 안 된다.
이 문서는 작업 지시 자료이며 서버 설치·설정·배포가 완료됐다는 기록이 아니다.

## 전달 파일과 CI/CD 변경

| 파일 | 용도 |
|---|---|
| `compose.redis.yaml` | Redis만 별도로 실행하는 서버용 Compose |
| `infra/redis/.env.example` | 서버 Redis와 세 API가 공유할 연결 설정 예시 |
| `infra/redis/check_connection.py` | 실제 환경변수로 AUTH/PING만 검사하는 배포 전 점검 |
| `scripts/verify_redis_sessions.py` | 일회성 DB/Redis에서 실제 JAR A/B를 검사하는 CI 전용 스크립트 |

일반 PR은 농업 단위 테스트와 JAR 빌드를 수행하며, 농업 통합 테스트 두 shard와 합산 커버리지 작업은 생략한다.
main push 또는 Actions의 수동 Run workflow에서는 기존 농업 통합 테스트 두 shard와 산출물 검증/커버리지 집계를 수행한다.
단위/통합 커버리지 수치의 통과 강제는 임시 비활성화 상태다.
`verify_compose_config.py`는 개발자 `.env`를 읽지 않고 임시 환경 파일로 기존/전체 구성을 검증한다.
별도 `Redis session sharing and isolation` 작업이 빌드된 세 실행 JAR를 두 인스턴스씩 띄워
세션 저장·A/B 공유·플랫폼 분리·CSRF·로그아웃·만료·프로세스 중단/재시작·은행 SSE를 검사한다.
요청 A의 저장 직전에 멈추고 B에서 로그아웃하거나 TTL을 만료시킨 뒤 A를 재개해,
부분 해시/세션이 재생성되지 않고 이전 쿠키가 양쪽에서 401인지 확인한다.
세 필수 메타데이터가 각각 누락된 해시도 삭제 후 401로 처리하는지 검사한다.
제어 장치 `scripts/redis-session-probe/SessionRaceInitializer.java`는 검증 때만 외부 클래스 경로로 로드하며 배포 JAR에 포함하지 않는다.
기존 저장소 재현은 동일 스크립트의 `--default-repository --race-only`로 실행할 수 있으며,
삭제된 세션의 늦은 저장 검사에서 실패하는 것이 예상 결과다. CI는 이 옵션 없이 전체 검사를 실행한다.
기존 MockHttpSession 기반 테스트는 test 리소스에서 Spring Session 자동설정만 제외한다.
실제 Redis 검사는 **test 리소스가 들어 있지 않은 배포용 JAR**로 수행하므로 이 제외 설정을 사용하지 않는다.

Redis 검증 성공도 기존 `deploy` 작업의 의존 조건에 추가했다.
보험/원뱅킹 JAR는 PR에서도 Redis 검증을 위해 아티팩트로 보관한다.
농업 JAR는 기존 `farm-ci-unit` 산출물을 재사용한다. main 배포는 기존 단위/통합 테스트와 산출물 검증 성공을 요구한다.
일반 PR도 실제 Redis 세션 검사는 유지하며, 생략한 농업 통합 테스트를 성공으로 간주하지 않는다.
`redis-session-verification` 아티팩트는 검사 결과/합성 실행 로그,
`redis-deployment-support` 아티팩트는 이 문서와 서버용 실행/연결 파일이다.

**CI의 Redis는 일회성 테스트용이다. CI 서비스 컨테이너가 배포 서버의 Redis를 설치해주지는 않는다.**
기존 CD는 JAR·React 파일을 전송하고 서버의 `/usr/local/bin/wonday-promote`를 실행한다.
그 도우미의 내부 구현은 이 저장소에서 확인할 수 없어 이번 변경에서 수정하지 않았다.
Redis 설치/환경 파일/기존 도우미의 사전점검은 서버 담당자가 아래 내용으로 반영해야 한다.
Redis는 API를 배포할 때마다 삭제하거나 재생성하지 않는다.

## HTTPS 프록시와 세션 쿠키

세 API는 `server.forward-headers-strategy: native`로 Nginx가 전달한 원래 요청의 HTTPS 여부를 인식한다.
Spring Session은 이 요청 정보로 `Secure` 속성을 결정하므로 HTTPS에서는 Secure 쿠키를 발급하고,
프록시 없는 로컬 HTTP 로그인도 유지한다. 별도 CookieSerializer나 Redis 저장 형식 변경은 없다.

서버 담당자는 HTTPS를 종료하는 Nginx의 각 API 프록시 location에서 아래 헤더가
클라이언트 입력을 그대로 전달하지 않고 Nginx가 확인한 값으로 덮어써지는지 확인한다.

```nginx
proxy_set_header X-Forwarded-Proto $scheme;
```

이 설정은 Nginx가 직접 HTTPS를 종료하는 현재 구조 기준이다. API 포트는 프록시에서만 접근하도록 유지한다.
Tomcat의 기본 내부 프록시 신뢰 범위를 사용하며, 모든 발신자를 신뢰하도록 넓히지 않는다.
기존 서버 환경에서 `SERVER_FORWARD_HEADERS_STRATEGY` 또는
`SERVER_SERVLET_SESSION_COOKIE_SECURE=false`를 별도로 지정했다면 코드 기본값을 덮어쓰므로 점검한다.
HTTPS 전용 배포에서는 `SERVER_SERVLET_SESSION_COOKIE_SECURE=true`로 명시할 수도 있다.
서버 Nginx/환경 파일은 저장소 밖이므로 이 문서 변경만으로 실제 반영됐다고 간주하지 않는다.

배포 후 각 서비스의 `/auth/csrf` 응답에서 `Set-Cookie`의 `Secure`, `HttpOnly`, `SameSite=Lax`를 확인한다.
로그인 시 세션 ID 회전, 로그인 유지, 로그아웃 후 이전 쿠키의 401도 확인한다.
확인 도구는 쿠키/CSRF 실제 값을 출력하거나 저장하지 않는다.

## 저장 경쟁과 로컬 실행 호환성

세 API의 `AtomicRedisSessionRepository`는 Spring Session의 해시 형식·직렬화·서비스 namespace를 유지한다.
기존 세션의 존재와 필수 메타데이터 확인, 세션 ID 회전, 변경 필드 저장, 만료 시각 적용은 하나의 Lua 실행으로 처리한다.
로그아웃/TTL 만료로 이미 삭제된 세션의 늦은 저장은 버린다. 불완전하거나 만료된 스냅샷은
읽은 메타데이터가 그대로일 때만 삭제하고 미인증으로 처리한다. Redis 장애는 정상 미인증으로 숨기지 않는다.

로컬 기존 `compose.yaml`은 MySQL·RabbitMQ만 정의하므로 Redis 비밀번호 없는 기존 `.env`도 읽을 수 있다.
전체 스택은 먼저 README 최초 설정에 따라 `.env`에 생성한 Redis 비밀번호를 추가하고
`docker compose -f compose.yaml -f compose.local.yaml up -d --wait`로 실행한다.
서버 Redis만 설치할 때는 아래의 독립 `compose.redis.yaml`을 사용한다.

## 1. 서버에서 Redis 준비

아래는 API가 현재 배포 서버의 호스트 프로세스로 실행되고 Redis도 같은 서버에 둘 때의 예시다.
Docker Engine 및 Compose 플러그인이 필요하다. 기존 MySQL/RabbitMQ/Nginx는 변경하지 않는다.
서버 전용 Redis 파일은 `/opt/wonday/redis/` 등 기존 릴리스 교체와 분리된 경로에 둔다.

1. `compose.redis.yaml`은 `/opt/wonday/redis/compose.redis.yaml`,
   `infra/redis/check_connection.py`는 `/opt/wonday/redis/check_connection.py`로 배치한다.
2. `infra/redis/.env.example`을 저장소 밖 `/etc/wonday/redis.env` 등에 복사한다.
3. `openssl rand -hex 32` 등으로 새 비밀번호를 생성해 예시 값을 교체한다.
   실제 값은 커밋·CI 로그·메신저에 올리지 않는다. 파일 소유/권한은 운영 정책에 맞춰 제한한다(예: root 소유 0600).
4. 다음 값으로 시작한다.

```dotenv
REDIS_BIND_ADDRESS=127.0.0.1
REDIS_HOST=127.0.0.1
REDIS_PORT=6379
REDIS_PASSWORD=실제_생성한_비밀번호
SESSION_TIMEOUT=30m
```

Redis 실행 스크립트는 32자 이상의 영문·숫자·`_`·`-` 비밀번호만 허용한다.
빈 값/예시 비밀번호를 거부하고, 비밀번호를 프로세스 명령행 대신 볼륨 내부 접근 제한 설정 파일에 기록한다.
설정 파일과 AOF가 들어 있는 Redis 볼륨은 외부 공유하지 않는다.

```bash
sudo docker compose -p wonday-redis \
  --env-file /etc/wonday/redis.env \
  -f /opt/wonday/redis/compose.redis.yaml up -d

sudo docker compose -p wonday-redis \
  --env-file /etc/wonday/redis.env \
  -f /opt/wonday/redis/compose.redis.yaml ps
```

컨테이너가 `healthy`인지 확인한다. 인증 없이 외부로 Redis6379를 공개하지 않는다.
이 Compose는 localhost에만 포트를 게시하며 AOF/everysec, noeviction을 사용한다.
AOF는 백업이나 이중화 자체가 아니다. 메모리 한도/호스트 여유/백업 정책은 서버 담당자가 용량에 맞춰 결정한다.

API도 컨테이너라면 `127.0.0.1`은 API 컨테이너 자신을 의미한다.
공유 Docker 네트워크의 서비스 주소 등 실제 네트워크 구조에 맞춰 `REDIS_HOST`를 설정해야 한다.
위 단일 호스트 예시를 컨테이너/다중 EC2 환경에 그대로 복사하지 않는다.

## 2. 세 API의 환경변수에 연결 설정 적용

Redis 컨테이너에 환경 파일을 전달하는 것과 API 프로세스에 전달하는 것은 별도다.
세 API 모두 같은 `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`를 받아야 한다.

생성한 값으로 환경 파일을 준비한 뒤 다음 명령으로 연결을 먼저 검사할 수 있다.
이 명령은 서버 환경 파일의 AUTH/PING만 확인하며 API 서비스의 환경 주입을 대신하지 않는다.

```bash
sudo sh -ec 'set -a; . /etc/wonday/redis.env; set +a; exec python3 /opt/wonday/redis/check_connection.py'
```

| API | 기본 namespace | 쿠키 이름 |
|---|---|---|
| 농업 | `wonday:session:farm` | `FARMSESSION` |
| 보험 | `wonday:session:insurance` | `INSURANCESESSION` |
| 원뱅킹 | `wonday:session:wonbank` | `WONBANKSESSION` |

namespace/쿠키는 애플리케이션에서 서비스별로 설정했다. 세 서비스에 공통
`SPRING_SESSION_DATA_REDIS_NAMESPACE`나 `SERVER_SERVLET_SESSION_COOKIE_NAME`을 덮어써서 합치지 않는다.
각 서비스의 A/B는 같은 namespace/쿠키를 유지한다. 세션 만료 기본은 마지막 요청 이후 30분이다.
Redis 장애 시 메모리 세션으로 자동 우회하지 않는다.

systemd를 사용하는 경우 기존 서비스/환경 파일을 먼저 확인한다.
CI 기록에는 `wonday-api@insurance.service`가 보이지만 실제 템플릿과 다른 서비스명은 담당자가 확인해야 한다.
확인된 템플릿이 `wonday-api@.service`라면 **기존 설정을 덮어쓰지 않고** 다음과 같은 drop-in을 추가할 수 있다.

```ini
# 예: /etc/systemd/system/wonday-api@.service.d/redis.conf
[Service]
EnvironmentFile=/etc/wonday/redis.env
ExecStartPre=/usr/bin/python3 /opt/wonday/redis/check_connection.py
```

`check_connection.py`는 동일 환경의 Redis AUTH/PING이 실패하면 비밀값 없이 비정상 종료한다.
이 예시는 **확인 후 반영할 추가 설정**이며 현재 서버 템플릿을 읽거나 수정한 결과가 아니다.
기존 배포 도우미에서 같은 점검을 호출하는 방식도 가능하다. 선택한 실행 위치에서 환경변수가 실제로 로드돼야 한다.
unit/drop-in 변경 시 daemon-reload와 API 재시작은 담당자가 배포 시점에 수행한다.

## 3. 코드 병합과 자동 배포

1. Redis healthy와 실제 API 실행 환경의 AUTH/PING 성공을 먼저 확인한다.
2. 세 API 연결 변수/쿠키 설정과 기존 Nginx 프록시를 확인한다.
3. PR의 최신 head CI가 통과한 뒤 main 반영 시점을 맞춘다.
4. 기존 `WONDAY_DEPLOY_ENABLED` 조건과 production 환경 규칙에 따라 자동 CD를 수행한다.
5. 자동 CI 생성·완료, CD 실행·성공, 실제 서비스 검증을 각각 구분한다.

이번 변경은 기존 Nginx 설정을 수정하지 않는다. 기존 설정 파일에는 접근하지 못했다.
HTTPS 뒤 Secure 쿠키/전달 헤더/CSRF 및 은행 SSE의 버퍼링·타임아웃은 실제 배포 환경에서 확인한다.
원뱅킹 쿠키가 `WONBANKSESSION`으로 바뀌고 세션 저장 방식이 바뀌므로 기존 로그인은 다시 필요할 수 있다.

## 4. 배포 후 확인과 복구

- 세 플랫폼에서 각각 로그인·새로고침·로그아웃한다. 보험 로그아웃이 다른 두 플랫폼을 로그아웃시키지 않아야 한다.
- 여러 인스턴스가 있다면 같은 쿠키로 A/B를 오가도 인증이 유지되고, B 로그아웃이 A에도 반영돼야 한다.
- 은행 SSE는 다른 인스턴스의 로그아웃/세션 만료 이후 다음 전송/heartbeat에서 연결을 정리한다.
  기존 heartbeat 기본 간격은 15초이며 클라이언트에 즉시 종료 이벤트를 보장하는 구조는 아니다.
- Redis 로그/메모리/디스크와 API 연결 오류를 점검한다. 쿠키/세션 내용/비밀번호를 진단 자료에 포함하지 않는다.
- Redis가 준비되지 않으면 새 릴리스 활성화를 중단한다. 이전 JAR/환경 설정으로 되돌릴 때는
  새로 추가한 ExecStartPre와 환경 파일의 영향도 함께 확인한다. Redis 볼륨을 삭제하지 않는다.

이 변경만으로 Redis 고가용성이나 무중단을 제공하지 않는다. 로컬·CI 검증 결과는 배포 서버 검증을 대신하지 않는다.

## AWS로 옮길 때

단일 Redis EC2를 Private Subnet에 두고 `REDIS_BIND_ADDRESS`는 해당 EC2의 private IP,
각 API의 `REDIS_HOST`는 그 private 주소로 바꾼다. API SG에서 오는6379만 허용한다.
localhost 바인딩을 그대로 두면 다른 EC2의 API가 접속할 수 없다.
API용 환경 파일만 바꾸고 Redis 실행·인증·영속 설정은 유지하는 방향이며, 사양·용량·장애 복구는 별도로 검증한다.
