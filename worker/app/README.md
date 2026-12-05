# RabbitMQ R1·R2 점수 워커

확정한 짧은 기상 필드(`date`, `wind`, `rn`, `temp`, `hum`)를 받는 실행 프로그램이다. 기존 CSV 파이프라인과 같은 정제·집계·Frozen ECOD·plan2 가중합을 사용한다. 재학습·보험 DB 접속·송금은 하지 않는다. 응답은 점수이며 보험서버가 취소 확인·지급 조건을 최종 적용한다.

## 로컬 실행

저장소 루트에서 실행한다. Python 3.12 또는 3.14를 사용할 수 있다. 아래는 3.14 예시다. 의존성은 별도 환경에 설치한다.

```bash
python3.14 -m venv .venv-worker
source .venv-worker/bin/activate
python -m pip install -r worker/requirements.txt

# 모델·기준표 해시 확인. RabbitMQ 연결 상태를 확인하는 명령은 아니다.
python -m worker.app --check

# RabbitMQ 없이 JSON 한 건 계산. 예시는 실제 청구가 아닌 가상 입력이다.
python -m worker.app --request worker/examples/request_r1.json
python -m worker.app --request worker/examples/request_r2.json

# 접속 비밀번호는 셸 환경 또는 배포 비밀 설정으로 주입한다.
export RABBITMQ_HOST=127.0.0.1
export RABBITMQ_PORT=5672
export RABBITMQ_USER=wonday
export RABBITMQ_VHOST=/
export RABBITMQ_PASSWORD='실제 RabbitMQ 비밀번호'
python -m worker.app
```

환경변수 `WORKER_STATE_PATH`의 기본값은 `worker/data/worker_state/rabbitmq_score_responses.sqlite3`다. 응답 저장소는 재시작 시에도 유지해야 한다. `WORK_GROUP_MAPPING_FILE`은 선택이며 아래 승인 코드 조합 표를 지정할 때 사용한다. 접속 설정을 읽기 위해 `.env` 파일을 자동 실행하거나 출력하지 않는다.

## Docker

```bash
docker compose -f compose.yaml -f compose.worker.yaml --profile worker up -d --build weather-worker
docker compose -f compose.yaml -f compose.worker.yaml logs -f weather-worker
```

기존 compose의 RabbitMQ와 사용자·vhost·비밀번호가 일치해야 한다. `.env`에는 기존 compose에서 요구하는 변수도 준비한다. RabbitMQ가 이미 초기화된 볼륨에서는 환경변수만 바꿔도 기존 계정 비밀번호가 바뀌지 않는다. Docker 이미지는 Python 3.12·NumPy 2.2.6·Pika 1.3.2를 사용한다. 영속 볼륨 `weather-worker-state`에 처리 결과를 저장한다.

단일 워커 복제본을 기준으로 한다. 여러 복제본의 로컬 SQLite 저장소는 서로 공유되지 않으므로, 확장할 때는 공용 멱등 저장소를 연결해야 한다. 보험서버도 `request_id`를 고유키로 처리해 같은 결과의 중복 지급을 막아야 한다.

## 요청

현재 본문 계약은 **`weather-score.v1`**이다. `docs/api`의 예전 긴 필드명 제안 JSON(`observed_at`, `temperature_c` 등)과 자동 호환되는 것은 아니다. 보험서버는 아래 확정 필드 구조로 보내야 한다. 큐 이름은 기존 제안과 동일하며 본문 스키마는 구분한다.

```json
{
  "schema_version": "weather-score.v1",
  "request_id": "example-HEAT",
  "claim_case_id": 123,
  "station_code": "486803A001",
  "cancellation_reason": "HEAT",
  "work": {
    "work_date": "2026-07-15",
    "work_start": "08:00",
    "work_end": "17:00",
    "timezone": "Asia/Seoul",
    "work_group_id": "OPEN_FIELD_HARVEST"
  },
  "observations": []
}
```

빈 관측 배열은 형식 오류가 아니라 자료 부족으로 `PENDING`이다. 정상 계산 가능한 전체 예제는 `worker/examples/request_r1.json`, `request_r2.json`에 있다.

| 필드 | 규칙 |
|---|---|
| request_id | 비어 있지 않은 문자열, 최대 200자. 재전송 시 같은 ID·같은 본문 사용 |
| claim_case_id | 양의 정수 |
| station_code | 앞의 0을 보존하는 문자열 |
| cancellation_reason | RAIN·WIND는 R1, HEAT는 R2. RAIN_WIND도 허용 |
| weather_reason_code | 이전 필드명 별칭. 두 이름이 함께 있으면 값이 같아야 함 |
| work.work_date | YYYY-MM-DD |
| work.work_start / work_end | 08:00 / 17:00 또는 해당 날짜의 ISO 시각. 현재 다른 작업창은 미지원 |
| work.timezone | Asia/Seoul |
| work.work_group_id | 보험서버가 확정한 여섯 작업군 중 하나 |
| work.is_mountain | 생략 또는 false. 현재 동결 참조는 비산지 지원 |
| observations | 관측 객체 배열. 상한 1,000개. 실제 누락 관측은 임의 생성하지 않음 |
| target_index | 선택. 보내면 취소 사유와 일치해야 함 |
| model_reference | 선택. 보내는 키·값은 `--check` 출력과 일치해야 함 |

### 관측값

```json
{"stn_Cd":"486803A001","date":"2026-07-15T08:10:00+09:00","temp":31.0,"hum":60.0}
```

- 요청의 `station_code`를 공통 사용하므로 관측별 `stn_Cd`는 생략 가능하다. 제공하면 일치해야 한다.
- `date`는 10분 구간 종료시각이다. UTC/오프셋 시각을 한국시간으로 정규화한다. 오프셋이 없는 시각은 명시한 Asia/Seoul로 해석한다.
- R1은 `wind`(10분 평균풍속, m/s), `rn`(**일 누적강수량, mm**)을 사용한다. 전날 08:00~당일 17:00 양 끝 포함 199개 관측이 기본이다.
- R2는 `temp`(실제 기온, ℃), `hum`(상대습도, %)을 사용한다. 당일 08:10~17:00의 54개 관측이다.
- 생략·null 센서값은 결측으로 판단한다. 정상 0은 유효하다. 숫자 문자열, bool, 음수 강수·풍속, 습도 0~100 범위 밖 값은 REJECTED다.
- 동일 시각의 동일 값은 합치고 다른 값은 거절한다. 예정 시각 중 누락은 PENDING, 08:11 같은 비정규 시각은 REJECTED다.
- 선택하지 않은 위험의 센서값은 계산에 사용하지 않는다. R1 요청에 기온·습도는 필요하지 않다.

### 공식 일강수량

R1은 필요한 경우 다음 선택 배열을 받는다. 필수 구간이 비어 있으면 임의로 일강수량을 시간별로 나누지 않는다. 자정 누적값만으로 이전 날 총량을 확정할 수 없으면 공식 자료가 없을 때 PENDING일 수 있다.

```json
"official_daily_rainfall": [{
  "station_code": "486803A001",
  "observation_date": "2026-07-14",
  "daily_rain_mm": 216.0,
  "data_status": "VALID"
}]
```

### 작업군 코드와 매핑

`OPEN_FIELD_HARVEST`, `OPEN_FIELD_TRANSPLANTING`, `OPEN_FIELD_PESTICIDE_SPRAYING`, `FACILITY_HARVEST`, `FACILITY_TRANSPLANTING`, `FACILITY_PESTICIDE_SPRAYING`을 지원한다. plan2를 고정 적용하며 기존 물리점수·가중치·학습 자산은 변경하지 않는다.

기본 계약에서는 보험서버가 매핑을 완료한 `work_group_id`를 보낸다. 워커가 이름으로 노지·시설을 추정하지 않는다. `work.agreedCropCode`, `work.agreedWorkTypeCode`도 보내면 다음 형식의 **승인된 실제 표**를 `WORK_GROUP_MAPPING_FILE`로 설정해야 한다. 매핑표 없이 코드쌍을 보내거나 미등록 조합이면 WORK_GROUP_UNRESOLVED, 확정 작업군과 다르면 WORK_GROUP_MISMATCH다.

```json
{"version":"승인된 표 버전","pairs":[
  {"agreedCropCode":"실제 작목코드","agreedWorkTypeCode":"실제 작업코드","work_group_id":"OPEN_FIELD_HARVEST"}
]}
```

실제 승인 매핑표는 제공되지 않았으므로 임의 조합을 등록하지 않았다.

## 응답

```json
{
  "request_id":"example-HEAT",
  "claim_case_id":123,
  "target_index":"R2",
  "score":99.998899,
  "status":"CALCULATED",
  "reason":null
}
```

성공·PENDING에는 `component_scores`, `data_quality`, `model_reference`도 포함한다. score는 피해·취소 확률이 아니다. 현재 응답은 지급액을 포함하지 않으며 지급 단계·취소 확인은 보험서버가 적용한다.

| 상태 | 의미 |
|---|---|
| CALCULATED | 점수 계산 완료. 지급 여부와 별개 |
| PENDING | 선택 지수 입력 부족·품질 보류. score=null |
| REJECTED | 형식·값·시간·작업군·버전·요청 ID 재사용 오류. score=null |
| FAILED | 내부 오류가 3회 시도까지 지속됨. score=null, INTERNAL_ERROR |

REJECTED의 reason은 `INVALID_JSON`, `INVALID_CLAIM_CASE_ID`, `INVALID_OBSERVATION_TYPE`, `INVALID_OBSERVATION_VALUE`, `INVALID_TEN_MINUTE_TIMESTAMP`, `STATION_MISMATCH`, `CONFLICTING_DUPLICATE_OBSERVATION`, `UNSUPPORTED_WORK_GROUP`, `WORK_GROUP_UNRESOLVED`, `WORK_GROUP_MISMATCH`, `UNSUPPORTED_WORK_WINDOW`, `MODEL_POLICY_VERSION_MISMATCH`, `REQUEST_ID_REUSED` 등 고정 코드다. 추적 불가능한 JSON은 응답 대상 ID가 없으므로 원문을 DLQ로 보낸다. JSON 파싱 불능이어도 AMQP message_id가 있으면 그 ID로 REJECTED를 반환한다.

## RabbitMQ 처리

`transport.json`에 exchange·queue·routing key가 있다. durable queue와 persistent 메시지, mandatory 발행과 publisher confirm을 사용한다.

| 항목 | 값 |
|---|---|
| Exchange | wonday.weather.assessment |
| 요청 큐 | wonday.weather.assessment.request.v1 |
| 요청 routing key | assessment.request.v1 |
| 결과 큐 | wonday.weather.assessment.result.v1 |
| 결과 routing key | assessment.result.v1 |
| AMQP message_id / correlation_id | 요청의 request_id와 동일 |
| 결과 message_id | request_id + :result:v1 |
| prefetch / auto_ack | 1 / false |

결과를 SQLite에 저장 → 결과 발행 확인 → 요청 ACK 순서다. 결과 발행 직후 연결이 끊기면 같은 결과가 다시 발행될 수 있다. 보험서버가 request_id 기준으로 중복 반영을 막는다. 같은 JSON은 키 순서와 무관하게 저장 결과를 재사용하고, 같은 ID의 다른 본문은 거절한다. 관측 배열 순서·추가 필드가 바뀌면 다른 본문이다. 기존 응답을 바꾸어 재계산하려면 새 요청 ID를 발급한다.

내부 계산 오류는 최초 처리 포함 최대 3회, 5초·30초 지연 큐를 사용한다. 최종 실패는 FAILED 응답과 원본 DLQ 보관을 수행한다. 발행 확인을 못 받으면 원본을 ACK하지 않는다. 연결 복구에는 1~30초 백오프를 적용한다. 기존 큐가 다른 인수로 선언돼 있으면 RabbitMQ가 오류를 내므로 운영자 확인이 필요하다. 요청·결과·DLQ 데이터에는 개인정보가 포함될 수 있어 보존기간·접근권한은 운영 환경에서 정해야 한다.

## 테스트

```bash
python -m unittest discover -s worker/tests -p 'test_*.py' -v
python -m unittest discover -s worker/code/pipeline -p 'test_*.py' -v
```

신규 테스트는 여섯 작업군과 세 사유, CSV 경로 대비 점수 일치, 결측·정상 0·공식 일강수, 시각·중복·매핑·버전 검증, 응답 저장 후 재시작 재사용, 발행 실패 시 ACK 방지, 재시도·DLQ를 검증한다. 모의 채널 테스트와 실제 브로커 통합시험은 별개다.

### 2026-12-04 검증 기록

- 로컬 Python 3.14에서 신규 워커 테스트 16개와 기존 CSV 파이프라인 테스트 12개 통과.
- Docker 이미지 빌드 성공. 빌드 문맥은 약 739KB이며 과거 원본 기상자료·환경변수 파일은 포함하지 않음.
- 별도 네트워크의 임시 RabbitMQ에서 실제 워커 프로세스로 6개 작업군 × RAIN/WIND/HEAT 18개 조합의 요청·응답과 직접 계산 결과 일치 확인.
- 워커 프로세스 재시작 후 저장 응답 재사용, 같은 ID의 다른 본문 거절, 결측 PENDING, 잘못된 관측 REJECTED 확인.
- 실제 TTL 5초·30초 재시도 후 FAILED 응답과 원본 DLQ 보관 확인.
- 통합시험은 `worker/tests/rabbitmq_smoke.py`를 사용했고 임시 컨테이너·네트워크는 정리함. 보험서버의 실제 발행·결과 DB 반영은 이 시험 범위에 포함하지 않음.

실제 브로커 시험을 다시 실행할 때는 **분리된 테스트 브로커**를 준비하고, 접속 환경변수와 `RABBITMQ_SMOKE_TEST=1`, `SMOKE_EXAMPLES=worker/examples`를 설정한 후 `python worker/tests/rabbitmq_smoke.py`를 실행한다. 앱의 실제 큐 이름을 사용하므로 운영 브로커에 연결하면 안 된다. 시험은 일시적인 내부 계산 오류를 의도적으로 발생시키며 정상 프로세스를 다시 시작하는 것을 포함한다.
