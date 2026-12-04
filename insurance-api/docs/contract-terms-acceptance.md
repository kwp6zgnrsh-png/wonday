# 보험 계약 약관 동의 여부 저장

- `insurance_contract.terms_accepted`에 보험 상품 약관 동의 여부를 저장한다. 동의 시각 컬럼은 추가하지 않는다.
- 가입 API의 기존 `termsAccepted=true` 검증을 유지하며, 검증한 요청 값을 계약 생성과 같은 트랜잭션에서 저장한다. 기존 `product_version_id`로 가입 당시 약관 본문을 식별한다.
- Flyway V21이 컬럼을 추가하고 기존 계약 전체를 `TRUE`로 보정한다. 이 보정은 팀에서 결정한 기존 데이터 처리 방침이며, 과거 체크박스 클릭 이력을 새로 복원하는 것은 아니다.
- 컬럼의 기본값은 `FALSE`다. V21 적용 이후 컬럼을 생략한 SQL INSERT가 자동으로 동의 완료를 기록하지 않도록 한다. 정상 가입 서버 코드는 요청의 동의값을 명시적으로 저장한다.
- 정상 배포는 보험 서버 시작 시 Flyway가 V21을 적용하므로 별도 수동 SQL 실행이 필요 없다. V20 이하의 기존 마이그레이션은 수정하지 않는다.
- 가입 요청/응답 DTO와 프론트 체크박스는 변경하지 않는다. 플랫폼 조회·연동 동의(`platform_link`)와 회원가입 동의 초안(`member_consent_draft`)은 별개로 유지한다.

## V21 중간 실패 복구

MySQL은 `ALTER TABLE`을 별도로 커밋한다. 컬럼 추가 후 기존 계약의 UPDATE가 실패하면, 단순 서버 재시작은 Flyway의 실패 기록 때문에 중단된다. `repair`도 테이블 변경을 되돌리지는 않는다.

V21은 컬럼 존재 여부를 확인하고 없을 때만 추가한다. 따라서 컬럼만 남아 있어도 보정을 이어갈 수 있다. 정상 완료한 V21은 Flyway가 다시 실행하지 않으므로 이후 신규 행의 기본값 FALSE를 TRUE로 덮어쓰지 않는다.

복구 순서:

1. 보험 서버의 쓰기를 중지하고 UPDATE 실패 원인(락 대기·권한 등)을 해소한다. `terms_accepted` 컬럼 상태와 Flyway의 실패 버전이 V21인지 확인한다.
2. **동일 릴리스의 전체 마이그레이션·DB 설정**으로 Flyway `repair()`를 실행한다. SQL 위치는 `classpath:db/migration`이며 기존 Java V8 마이그레이션도 포함해야 한다. 다른 버전의 검증 오류가 함께 있으면 그 원인부터 확인한다.
3. 같은 구성으로 `migrate()`를 실행하거나 보험 서버를 다시 시작한다. V21이 기존 컬럼을 유지하고 기존 계약을 TRUE로 보정한 뒤 정상 완료된다.
4. V21 성공 이력, 기존 계약의 TRUE와 나머지 계약 정보 보존을 확인한다. 이후 컬럼 생략 INSERT의 기본값은 FALSE다.

Flyway API를 사용하는 운영 복구 도구의 구성 예시는 다음과 같다. `database`에는 배포와 같은 DataSource를 전달한다.

```java
Flyway flyway = Flyway.configure()
    .dataSource(database)
    .locations("classpath:db/migration")
    .javaMigrations(new V8__encrypt_legacy_member_identity())
    .load();
flyway.repair();
flyway.migrate();
```

실패 이력 정리는 운영자가 원인을 해소한 뒤 명시적으로 수행한다. 서버 시작 시 무조건 `repair`하는 코드는 추가하지 않았다. 정상 배포에는 별도 SQL이나 복구 작업이 필요 없다.

검증은 V20에서 기존 계약과 UPDATE 실패 트리거를 준비하고 V21을 실행해, 컬럼만 커밋된 상태와 실패 이력을 실제 MySQL에서 재현한다. 실패 원인을 제거한 뒤 위와 같은 `repair`→`migrate`로 복구하며, 기존 계약 TRUE·계약 내용 보존·다른 Flyway 이력 보존·신규 INSERT 기본값 FALSE를 확인한다.

근거: [MySQL Atomic DDL](https://dev.mysql.com/doc/refman/8.4/en/atomic-ddl.html), [Flyway repair](https://documentation.red-gate.com/flyway/reference/commands/repair).
