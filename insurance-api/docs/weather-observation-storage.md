# 기상 관측값 정규화 저장

저장된 `weather_collection.payload_pages_json`을 읽어 `weather_observation`에 관측값을 저장한다. 외부 기상 API를 다시 호출하지 않는다.

| 원본 필드 | 저장 컬럼 | 처리 |
| --- | --- | --- |
| `temp` | `temperature_c` | 기온 그대로 |
| `hum` | `humidity_pct` | 상대습도, 0~100 |
| `wind` (없으면 `wn`) | `wind_speed_ms` | 평균풍속 그대로, 음수 불가. 품질 키는 `wn` |
| `rn` | `rainfall_mm` | 누적강수량 그대로, 음수 불가 |
| `date` | `observed_at` | GMT+9 시각을 UTC로 변환 |

- `-`·빈 문자열·누락 필드는 null 및 `MISSING`으로 저장한다. 숫자 0은 유효 관측값이다.
- 숫자 형식·DB 정밀도·위 범위 검사에 실패한 필드는 null 및 `INVALID`로 저장한다. 소수점은 임의로 반올림하지 않는다.
- `value_quality_json`에 필드별 `OBSERVED / MISSING / INVALID`를 기록한다. 하나라도 누락·부적합하면 행의 `quality_status`는 `INCOMPLETE`다.
- 10분 단위 관측 시각만 허용한다. 빠진 시각의 행을 만들거나 보간하지 않는다.
- 원본 XML·알 수 없는 추가 필드·누적강수량은 변경하지 않는다. 강수 차분·자정 초기화·모델 품질 판단은 하지 않는다.

## 원본과 정규화 버전

- `source_collection_id`, `source_observation_date`, `source_observed_at`, `normalization_version`을 함께 저장한다. 현재 버전은 `rda-tenmin-v2`이다. v1은 풍속을 `<wn>`에서만 읽어, 실제 응답처럼 `<wind>`로 오는 풍속이 모두 비어 저장됐다. v2로 바뀌면 정규화 작업이 저장된 원본을 새 버전으로 다시 정리하며, v1 행은 기록으로 남고 위험지수 계산은 v2만 읽는다.
- 원본 `24:00`은 다음 날 00:00으로 변환한다. 원래 날짜·시각 표기는 보존한다.
- 서로 다른 수집 원본은 같은 시각이어도 덮어쓰지 않는다. 수정 응답과 날짜 경계의 누적값이 모두 보존된다.
- **조회 시 사용할 원본 ID와 버전을 반드시 지정한다.** 현재 작업의 성공 자료는 `weather_collection_job.last_collection_id`를 기준으로 선택한다. 관측소·시각만으로 여러 원본을 합치거나 `MAX(weather_observation.id)`로 최신 자료를 판단하지 않는다.
- 같은 내용이 A → B → A로 재수신되어 원본 A가 재사용되어도, A의 정규화 자료를 그대로 다시 선택할 수 있다.
- V14 마이그레이션은 기존 관측값을 `legacy`로 보존한다. 기존 값에 출처를 추정해서 연결하지 않는다.

## 실행·오류 처리

- 전용 스케줄러가 60초마다 처리 가능한 원본 최대 20개를 변환한다. 서버 시작 후 첫 실행도 60초 후다.
- `WEATHER_NORMALIZATION_ENABLED` 기본값 true, `WEATHER_NORMALIZATION_DELAY_MS` 기본값 60000.
- 동일 원본 행의 JPA 비관적 잠금으로 중복 변환을 직렬화한다. 원본 잠금 조회의 JDBC 쿼리 제한은 2초다. 관측값·완료 상태는 같은 트랜잭션에서 저장한다.
- 정규화는 `weatherNormalizationTaskScheduler`에서 실행한다. 원본 수집·청구 접수·18시 근무 변경 조회와 스레드를 공유하지 않는다.
- DB 오류는 전체 변환을 롤백한 뒤 별도 트랜잭션으로 `weather_normalization_retry`에 실패 횟수·다음 시각을 저장한다. 저장 오류 원본은 1분 뒤 다시 시도한다.
- 최초에는 수집 시각, 재시도에는 예정 시각이 오래된 원본부터 처리한다. 최근 20개가 반복 실패하거나 새 원본이 유입돼도 오래 기다린 처리 가능 원본을 순회한다.
- 처리 선점은 별도 트랜잭션으로 먼저 커밋하며 여러 서버의 중복 선점을 막는다. 실행이 중단되면 2분 뒤 다시 처리할 수 있다. 예약 저장 자체가 실패해도 이미 커밋된 선점 시각이 남는다.
- 재시도 기록은 원본 FK 잠금을 사용하지 않는다. 원본 잠금 시간 초과 후에도 예약을 저장할 수 있어야 한다. 후보 조회에서는 실제 원본과 연결해 삭제된 원본은 선택하지 않는다.
- V15가 재시도 테이블을 추가한다. 기존 V14 관측값·원본·완료 상태는 보존한다.
- 원본 형식 오류는 `FAILED / INVALID_WEATHER_OBSERVATION_SOURCE`, 등록 관측소 없음은 `FAILED / WEATHER_OBSERVATION_STATION_NOT_FOUND`로 기록한다. 다른 원본 처리는 계속한다.
- 형식 오류는 반복 자동 처리하지 않는다. 관리자 재처리 API를 명시적으로 호출할 수 있다. 성공 원본은 재호출해도 중복 저장하지 않는다.
- 원본 수집 성공과 정규화 성공은 별개다. 정규화 성공도 모델 입력 완전성·품질 통과·지급 가능을 의미하지 않는다.

## 관리자 API

`GET /api/admin/weather/collections/{id}/normalization`

```json
{
  "collectionId": 501,
  "normalizationVersion": "rda-tenmin-v2",
  "state": "SUCCEEDED",
  "rowCount": 144,
  "errorCode": null,
  "normalizedAt": "2026-12-01T17:31:00+09:00",
  "storageFailureCount": 0,
  "nextAttemptAt": null,
  "lastStorageErrorCode": null
}
```

- 미처리는 `PENDING`, 0건, 시각 null. 빈 원본은 `SUCCEEDED`, 0건으로 구분한다.
- 저장 장애로 대기하면 `storageFailureCount`, GMT+9 `nextAttemptAt`, `lastStorageErrorCode`를 함께 제공한다. 완료 후에는 다음 시각·저장 오류 코드를 비우고 실패 횟수는 보존한다.
- `POST` 같은 경로: 저장 원본을 재처리한다. ADMIN 세션·CSRF 필요, 외부 API 호출 없음.
- 원본 잠금 조회 제한을 초과하면 503 `WEATHER_OBSERVATION_LOCK_TIMEOUT`을 반환한다.
- 조회도 ADMIN만 허용하며 `Cache-Control: no-store`를 반환한다. 존재하지 않는 원본은 404 `WEATHER_COLLECTION_NOT_FOUND`다.
- 이 PR은 관리자 화면·RabbitMQ·R1/R2 계산·결측 보완·지급 판단을 연결하지 않는다.
