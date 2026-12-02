package com.wonday.wonbankapi.accountgrant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("계좌 동의 만료 시각 저장 범위")
class AccountGrantExpiryServiceTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long LINK_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;

	private static final String ACCOUNT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private AccountAccessGrantRepository grants;

	private AccountGrantService service;

	@BeforeEach
	void setUp() {
		service = new AccountGrantService(customers, links, accounts, grants, TestFixtures.CLOCK);

		ExternalMemberLink link = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.FARM, "42",
			TestFixtures.nowUtc().minusDays(1));
		ReflectionTestUtils.setField(link, "id", LINK_ID);

		BankAccount account = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(
			Optional.of(TestFixtures.customer(CUSTOMER_ID)));
		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));
		when(accounts.findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID)).thenReturn(Optional.of(account));
	}

	@ParameterizedTest
	@MethodSource("validMaximumDates")
	@DisplayName("UTC 정규화·마이크로초 절삭 후 최대 저장 시각이면 허용한다")
	void acceptsMaximumStoredDate(OffsetDateTime input) {
		stubSave();

		AccountGrantResponse response = service.create(CUSTOMER_ID, request(input));

		ArgumentCaptor<AccountAccessGrant> captor = ArgumentCaptor.forClass(AccountAccessGrant.class);

		verify(grants).saveAndFlush(captor.capture());

		assertThat(captor.getValue().getExpiresAt()).isEqualTo(MYSQL_MAX);
		assertThat(response.expiresAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.expiresAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()).isEqualTo(MYSQL_MAX);
	}

	static Stream<OffsetDateTime> validMaximumDates() {
		OffsetDateTime maximum = MYSQL_MAX.atOffset(ZoneOffset.UTC);

		return Stream.of(maximum, maximum.withOffsetSameInstant(ZoneOffset.ofHours(9)),
			maximum.withOffsetSameInstant(ZoneOffset.ofHours(-9)), maximum.withNano(999_999_999));
	}

	@ParameterizedTest
	@MethodSource("invalidDates")
	@DisplayName("저장 범위 초과와 UTC 변환 오버플로는 400이며 저장하지 않는다")
	void rejectsOutOfRangeDate(OffsetDateTime input) {
		assertThatThrownBy(() -> service.create(CUSTOMER_ID, request(input))).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

		verifyNoInteractions(grants);
	}

	static Stream<OffsetDateTime> invalidDates() {
		return Stream.of(OffsetDateTime.parse("9999-12-31T23:59:59-01:00"),
			MYSQL_MAX.plusNanos(1000).atOffset(ZoneOffset.UTC),
			LocalDateTime.of(1000, 1, 1, 0, 0).atOffset(ZoneOffset.ofHours(1)),
			OffsetDateTime.of(LocalDateTime.MAX, ZoneOffset.ofHours(-18)),
			OffsetDateTime.of(LocalDateTime.MIN, ZoneOffset.ofHours(18)));
	}

	@Test
	@DisplayName("만료 시각을 지정하지 않은 동의는 기존처럼 허용한다")
	void allowsNoExpiry() {
		stubSave();

		AccountGrantResponse response = service.create(CUSTOMER_ID, request(null));

		assertThat(response.expiresAt()).isNull();

		ArgumentCaptor<AccountAccessGrant> captor = ArgumentCaptor.forClass(AccountAccessGrant.class);

		verify(grants).saveAndFlush(captor.capture());
		assertThat(captor.getValue().getExpiresAt()).isNull();
	}

	private void stubSave() {
		when(grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID,
			Scope.ACCOUNT_VERIFY)).thenReturn(Optional.empty());

		when(grants.saveAndFlush(any(AccountAccessGrant.class))).thenAnswer(invocation -> invocation.getArgument(0));
	}

	private AccountGrantRequest request(OffsetDateTime expiresAt) {
		return new AccountGrantRequest(LINK_ID, ACCOUNT_REF, Scope.ACCOUNT_VERIFY, "v1", expiresAt);
	}
}