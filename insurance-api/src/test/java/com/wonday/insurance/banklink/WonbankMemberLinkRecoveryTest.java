package com.wonday.insurance.banklink;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankHttpClient;
import com.wonday.insurance.banking.WonbankHttpResponse;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banking.WonbankMemberLinkRequest;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.member.IdentityCipher;
import com.wonday.insurance.member.IdentityType;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=true", "insurance.wonbank.base-url=http://127.0.0.1:18084",
	"insurance.wonbank.service-token=insurance-test-token", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@Import(WonbankMemberLinkRecoveryTest.TestConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("원뱅킹 회원 연결 저장 실패 및 재시도 복구 통합 테스트")
class WonbankMemberLinkRecoveryTest {

	private static final String API = "/api/banking/member-link";
	private static final String REMOTE_API = "/api/internal/member-links";

	private static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private IdentityCipher identityCipher;

	@Autowired
	private FailOnceStore failureStore;

	@MockitoBean
	private WonbankHttpClient http;

	private final AtomicInteger remoteCalls = new AtomicInteger();
	private final AtomicInteger remoteCreations = new AtomicInteger();
	private final AtomicBoolean remoteLinked = new AtomicBoolean();

	private long memberId;
	private String customerRef;
	private MockHttpSession session;

	@BeforeEach
	void setUp() throws Exception {
		failureStore.resetFailure();

		String loginId = "bank-recovery-" + UUID.randomUUID();

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, ?, 'Bank Recovery Test', 'WORKER', 'DOMESTIC')
			""", loginId, PASSWORD_HASH);

		String ciphertext = identityCipher.encrypt(memberId, IdentityType.RESIDENT_REGISTRATION_NUMBER,
			"0000000000000");

		jdbc.update("""
			update member
			set phone = '01000000000',
			    identity_type = 'RESIDENT_REGISTRATION_NUMBER',
			    identity_number_ciphertext = ?
			where id = ?
			""", ciphertext, memberId);

		customerRef = UUID.randomUUID().toString();
		session = login(loginId);
	}

	@Test
	@DisplayName("원뱅킹 성공 후 보험 INSERT가 롤백돼도 재시도로 같은 연결을 저장할 수 있다")
	void recoversAfterLocalInsertRollback() throws Exception {
		stubRemote(false);
		failureStore.armFailure();

		mvc.perform(post(API).session(session).with(csrf()))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("WONBANK_LINK_STORAGE_UNAVAILABLE"));

		// 실패는 INSERT 전에 발생한 것이 아니다.
		assertThat(failureStore.observedRowsBeforeFailure()).isEqualTo(1);

		// 트랜잭션 종료 후에는 INSERT가 롤백돼야 한다.
		assertThat(localCount()).isZero();

		// 모의 원뱅킹에는 연결이 생성된 상태다.
		assertThat(remoteCreations.get()).isEqualTo(1);
		assertThat(remoteCalls.get()).isEqualTo(1);

		JsonNode recovered = responseJson(successfulLink());

		assertThat(recovered.get("linked").booleanValue()).isTrue();
		assertThat(recovered.get("linkId").longValue()).isEqualTo(memberId);
		assertThat(recovered.get("customerRef").asString()).isEqualTo(customerRef);

		assertThat(localCount()).isEqualTo(1);
		assertThat(remoteCalls.get()).isEqualTo(2);
		assertThat(remoteCreations.get()).isEqualTo(1);

		mvc.perform(get(API).session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.linked").value(true))
			.andExpect(jsonPath("$.customerRef").value(customerRef));

		// GET은 원뱅킹을 재호출하지 않는다.
		assertThat(remoteCalls.get()).isEqualTo(2);
	}

	@Test
	@DisplayName("원뱅킹 연결 후 응답이 유실돼도 동일 회원 재시도로 연결을 복구한다")
	void recoversAfterRemoteResponseIsLost() throws Exception {
		stubRemote(true);

		mvc.perform(post(API).session(session).with(csrf()))
			.andExpect(status().isGatewayTimeout())
			.andExpect(jsonPath("$.code").value("WONBANK_TIMEOUT"));

		assertThat(localCount()).isZero();
		assertThat(remoteCreations.get()).isEqualTo(1);

		successfulLink();

		assertThat(localCount()).isEqualTo(1);
		assertThat(remoteCalls.get()).isEqualTo(2);
		assertThat(remoteCreations.get()).isEqualTo(1);
	}

	@Test
	@DisplayName("기존 연결의 재확인 저장이 실패해도 최초 연결과 확인 시각을 보존한다")
	void preservesExistingConnectionWhenUpdateRollsBack() throws Exception {
		stubRemote(false);
		successfulLink();

		Map<String, Object> before = storedConnection();

		failureStore.armFailure();

		mvc.perform(post(API).session(session).with(csrf()))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("WONBANK_LINK_STORAGE_UNAVAILABLE"));

		assertThat(failureStore.observedRowsBeforeFailure()).isEqualTo(1);
		assertThat(localCount()).isEqualTo(1);

		assertThat(storedConnection()).isEqualTo(before);

		successfulLink();

		assertThat(localCount()).isEqualTo(1);
		assertThat(remoteCreations.get()).isEqualTo(1);
		assertThat(remoteCalls.get()).isEqualTo(3);
	}

	private void stubRemote(boolean loseFirstResponse) {
		// 같은 회원의 재호출에는 기존 연결을 반환하는 동작을 모의한다.
		when(http.post(eq(REMOTE_API), anyString())).thenAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			JsonNode request = objectMapper.readTree((String)invocation.getArgument(1));

			assertThat(request.get("externalMemberId").asString()).isEqualTo(Long.toString(memberId));

			int callNumber = remoteCalls.incrementAndGet();

			if (remoteLinked.compareAndSet(false, true)) {
				remoteCreations.incrementAndGet();
			}

			if (loseFirstResponse && callNumber == 1) {
				throw new WonbankCommunicationException(Reason.TIMEOUT);
			}

			return new WonbankHttpResponse(200, objectMapper.writeValueAsString(
				Map.of("linkId", memberId, "customerRef", customerRef, "serviceCode", "INSURANCE", "externalMemberId",
					Long.toString(memberId))));
		});
	}

	private MvcResult successfulLink() throws Exception {
		return mvc.perform(post(API).session(session).with(csrf()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.linked").value(true))
			.andReturn();
	}

	private JsonNode responseJson(MvcResult result) throws Exception {
		return objectMapper.readTree(result.getResponse().getContentAsString());
	}

	private long localCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from wonbank_member_link
			where member_id = ?
			""", Long.class, memberId));
	}

	private Map<String, Object> storedConnection() {
		return jdbc.queryForMap("""
			select id, member_id, wonbank_link_id,
			       wonbank_customer_ref, linked_at, last_verified_at
			from wonbank_member_link
			where member_id = ?
			""", memberId);
	}

	private MockHttpSession login(String loginId) throws Exception {
		return Objects.requireNonNull((MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(loginId, PASSWORD)))
			.andExpect(status().isNoContent())
			.andReturn()
			.getRequest()
			.getSession(false));
	}

	private long insert(String sql, Object... values) {
		GeneratedKeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < values.length; index++) {
				statement.setObject(index + 1, values[index]);
			}

			return statement;
		}, holder);

		return Objects.requireNonNull(holder.getKey()).longValue();
	}

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class TestConfig {

		@Bean
		@Primary
		FailOnceStore recoveryTestStore(MemberAccessService members, WonbankMemberIdentityReader identityReader,
			WonbankMemberLinkRepository links, EntityManager entityManager, Clock clock, JdbcTemplate jdbc) {
			return new FailOnceStore(members, identityReader, links, entityManager, clock, jdbc);
		}
	}

	/* kwp6zgnrsh */
	static class FailOnceStore extends WonbankMemberLinkStore {

		private final AtomicBoolean failNext = new AtomicBoolean();
		private final AtomicInteger observedRows = new AtomicInteger();
		private final JdbcTemplate jdbc;

		FailOnceStore(MemberAccessService members, WonbankMemberIdentityReader identityReader,
			WonbankMemberLinkRepository links, EntityManager entityManager, Clock clock, JdbcTemplate jdbc) {
			super(members, identityReader, links, entityManager, clock);

			this.jdbc = jdbc;
		}

		void armFailure() {
			observedRows.set(0);
			failNext.set(true);
		}

		void resetFailure() {
			observedRows.set(0);
			failNext.set(false);
		}

		int observedRowsBeforeFailure() {
			return observedRows.get();
		}

		@Override
		@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
		public WonbankMemberLink confirm(long memberId, WonbankMemberLinkRequest request,
			WonbankMemberLinkResponse response) {
			// 운영 저장 코드를 그대로 실행한다.
			WonbankMemberLink saved = super.confirm(memberId, request, response);

			if (failNext.compareAndSet(true, false)) {
				Integer rows = jdbc.queryForObject("""
					select count(*)
					from wonbank_member_link
					where member_id = ?
					""", Integer.class, memberId);

				observedRows.set(Objects.requireNonNull(rows));

				throw new DataAccessResourceFailureException("테스트용 저장 후 오류");
			}

			return saved;
		}
	}
}