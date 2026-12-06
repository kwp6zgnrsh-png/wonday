package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankCommunicationException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banking.WonbankMemberLinkRequest;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.member.NationalityType;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 회원 연결 저장 서비스 단위 테스트")
class WonbankMemberLinkStoreTest {

	private static final long MEMBER_ID = 123L;
	private static final long REMOTE_LINK_ID = 7L;

	private static final String CUSTOMER_REF = "11111111-2222-4333-8444-555555555555";

	private static final String OTHER_CUSTOMER_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final LocalDateTime FIRST_LINKED_AT = LocalDateTime.of(2026, 12, 5, 0, 0);

	private static final Instant NOW = Instant.parse("2026-12-05T01:00:00Z");

	@Mock
	private MemberAccessService members;

	@Mock
	private WonbankMemberIdentityReader identityReader;

	@Mock
	private WonbankMemberLinkRepository links;

	@Mock
	private EntityManager entityManager;

	private WonbankMemberLinkStore store;

	@BeforeEach
	void setUp() {
		store = new WonbankMemberLinkStore(members, identityReader, links, entityManager,
			Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Test
	@DisplayName("회원 잠금과 현재 정보 검증 후 최초 연결을 저장한다")
	void savesFirstConnection() {
		WonbankMemberLinkRequest request = request();

		when(identityReader.read(MEMBER_ID)).thenReturn(request);
		when(links.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.empty());
		when(links.findByWonbankLinkId(REMOTE_LINK_ID)).thenReturn(Optional.empty());

		when(links.saveAndFlush(any(WonbankMemberLink.class))).thenAnswer(invocation -> invocation.getArgument(0));

		WonbankMemberLink saved = store.confirm(MEMBER_ID, request, response());

		assertThat(saved.getMemberId()).isEqualTo(MEMBER_ID);
		assertThat(saved.getWonbankLinkId()).isEqualTo(REMOTE_LINK_ID);
		assertThat(saved.getWonbankCustomerRef()).isEqualTo(CUSTOMER_REF);

		LocalDateTime expectedTime = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

		assertThat(saved.getLinkedAt()).isEqualTo(expectedTime);
		assertThat(saved.getLastVerifiedAt()).isEqualTo(expectedTime);

		InOrder order = inOrder(members, identityReader, links);

		order.verify(members).lockWorker(MEMBER_ID);
		order.verify(identityReader).read(MEMBER_ID);
		order.verify(links).findLockedByMemberId(MEMBER_ID);
		order.verify(links).findByWonbankLinkId(REMOTE_LINK_ID);

		ArgumentCaptor<WonbankMemberLink> savedCaptor = ArgumentCaptor.forClass(WonbankMemberLink.class);

		order.verify(links).saveAndFlush(savedCaptor.capture());

		assertThat(savedCaptor.getValue()).isSameAs(saved);
		verifyNoInteractions(entityManager);
	}

	@Test
	@DisplayName("같은 연결은 잠금 후 갱신하고 새 행을 만들지 않는다")
	void confirmsExistingConnection() {
		WonbankMemberLinkRequest request = request();

		WonbankMemberLink existing = WonbankMemberLink.confirmed(MEMBER_ID, response(), FIRST_LINKED_AT);

		when(identityReader.read(MEMBER_ID)).thenReturn(request);
		when(links.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.of(existing));
		when(links.findByWonbankLinkId(REMOTE_LINK_ID)).thenReturn(Optional.of(existing));

		WonbankMemberLink result = store.confirm(MEMBER_ID, request, response());

		assertThat(result).isSameAs(existing);
		assertThat(result.getLinkedAt()).isEqualTo(FIRST_LINKED_AT);
		assertThat(result.getLastVerifiedAt()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));

		InOrder order = inOrder(members, identityReader, links, entityManager);

		order.verify(members).lockWorker(MEMBER_ID);
		order.verify(identityReader).read(MEMBER_ID);
		order.verify(links).findLockedByMemberId(MEMBER_ID);
		order.verify(links).findByWonbankLinkId(REMOTE_LINK_ID);
		order.verify(entityManager).refresh(existing, LockModeType.PESSIMISTIC_WRITE);
		order.verify(links).flush();

		verify(links, never()).saveAndFlush(any(WonbankMemberLink.class));
	}

	@ParameterizedTest(name = "변경된 회원 정보={0}")
	@ValueSource(strings = {"이름", "전화번호", "국적", "식별번호"})
	@DisplayName("외부 호출 중 회원 정보가 변경되면 연결을 저장하지 않는다")
	void rejectsChangedMemberInformation(String change) {
		WonbankMemberLinkRequest sentRequest = request();

		WonbankMemberLinkRequest currentRequest = new WonbankMemberLinkRequest("123",
			"이름".equals(change) ? "변경된 회원" : "테스트 회원",
			"국적".equals(change) ? NationalityType.FOREIGN : NationalityType.DOMESTIC,
			"전화번호".equals(change) ? "01011111111" : "01000000000",
			"식별번호".equals(change) ? "0000000000001" : "0000000000000");

		when(identityReader.read(MEMBER_ID)).thenReturn(currentRequest);

		assertThatThrownBy(() -> store.confirm(MEMBER_ID, sentRequest, response())).isInstanceOfSatisfying(
			WonbankMemberLinkException.class, exception -> {
				assertThat(exception.getStatus().value()).isEqualTo(409);
				assertThat(exception.getCode()).isEqualTo("MEMBER_INFORMATION_CHANGED");
				assertThat(exception.getMessage()).doesNotContain(sentRequest.phone(), sentRequest.identityNumber());
			});

		verifyNoInteractions(links, entityManager);
	}

	@Test
	@DisplayName("회원 잠금 단계에서 권한이 거절되면 저장하지 않는다")
	void rejectsChangedRole() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.FORBIDDEN, "Worker account required");

		org.mockito.Mockito.doThrow(failure).when(members).lockWorker(MEMBER_ID);

		assertThatThrownBy(() -> store.confirm(MEMBER_ID, request(), response())).isSameAs(failure);

		verifyNoInteractions(identityReader, links, entityManager);
	}

	@Test
	@DisplayName("현재 회원 정보를 다시 읽지 못하면 연결을 저장하지 않는다")
	void propagatesIdentityReadFailure() {
		WonbankMemberLinkException failure = new WonbankMemberLinkException(HttpStatus.CONFLICT,
			"MEMBER_IDENTITY_INCOMPLETE", "본인확인 정보를 보완해 주세요.");

		when(identityReader.read(MEMBER_ID)).thenThrow(failure);

		assertThatThrownBy(() -> store.confirm(MEMBER_ID, request(), response())).isSameAs(failure);

		verifyNoInteractions(links, entityManager);
	}

	@Test
	@DisplayName("다른 보험 회원의 응답은 연결 조회나 저장 전에 거절한다")
	void rejectsResponseForDifferentMember() {
		when(identityReader.read(MEMBER_ID)).thenReturn(request());

		WonbankMemberLinkResponse differentOwner = new WonbankMemberLinkResponse(REMOTE_LINK_ID, CUSTOMER_REF,
			"INSURANCE", "456");

		assertThatThrownBy(() -> store.confirm(MEMBER_ID, request(), differentOwner)).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INVALID_RESPONSE));

		verifyNoInteractions(links, entityManager);
	}

	@Test
	@DisplayName("다른 보험 회원에게 저장된 원뱅킹 연결은 사용할 수 없다")
	void rejectsRemoteLinkOwnedByAnotherMember() {
		when(identityReader.read(MEMBER_ID)).thenReturn(request());
		when(links.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.empty());

		WonbankMemberLink anotherMemberLink = WonbankMemberLink.confirmed(456L,
			new WonbankMemberLinkResponse(REMOTE_LINK_ID, CUSTOMER_REF, "INSURANCE", "456"), FIRST_LINKED_AT);

		when(links.findByWonbankLinkId(REMOTE_LINK_ID)).thenReturn(Optional.of(anotherMemberLink));

		assertThatThrownBy(() -> store.confirm(MEMBER_ID, request(), response())).isInstanceOfSatisfying(
			WonbankMemberLinkException.class,
			exception -> assertThat(exception.getCode()).isEqualTo("WONBANK_LINK_OWNER_CONFLICT"));

		verify(links, never()).saveAndFlush(any(WonbankMemberLink.class));
		verify(links, never()).flush();
		verifyNoInteractions(entityManager);
	}

	@ParameterizedTest(name = "기존 연결과 다른 값={0}")
	@ValueSource(strings = {"연결 ID", "고객 참조값"})
	@DisplayName("기존과 다른 원뱅킹 연결로 자동 교체하지 않는다")
	void rejectsReplacingExistingConnection(String change) {
		WonbankMemberLinkResponse originalResponse = new WonbankMemberLinkResponse(
			"연결 ID".equals(change) ? 8L : REMOTE_LINK_ID, "고객 참조값".equals(change) ? OTHER_CUSTOMER_REF : CUSTOMER_REF,
			"INSURANCE", "123");

		WonbankMemberLink existing = WonbankMemberLink.confirmed(MEMBER_ID, originalResponse, FIRST_LINKED_AT);

		when(identityReader.read(MEMBER_ID)).thenReturn(request());
		when(links.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.of(existing));
		when(links.findByWonbankLinkId(REMOTE_LINK_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> store.confirm(MEMBER_ID, request(), response())).isInstanceOfSatisfying(
			WonbankMemberLinkException.class,
			exception -> assertThat(exception.getCode()).isEqualTo("WONBANK_CONNECTION_CHANGED"));

		assertThat(existing.getWonbankLinkId()).isEqualTo(originalResponse.linkId());
		assertThat(existing.getWonbankCustomerRef()).isEqualTo(originalResponse.customerRef());
		assertThat(existing.getLastVerifiedAt()).isEqualTo(FIRST_LINKED_AT);

		verify(entityManager).refresh(existing, LockModeType.PESSIMISTIC_WRITE);

		verify(links, never()).flush();
		verify(links, never()).saveAndFlush(any(WonbankMemberLink.class));
	}

	@Test
	@DisplayName("DB 저장 오류를 성공 결과로 바꾸지 않는다")
	void propagatesDatabaseFailure() {
		when(identityReader.read(MEMBER_ID)).thenReturn(request());
		when(links.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.empty());
		when(links.findByWonbankLinkId(REMOTE_LINK_ID)).thenReturn(Optional.empty());

		DataIntegrityViolationException failure = new DataIntegrityViolationException("테스트용 저장 실패");

		when(links.saveAndFlush(any(WonbankMemberLink.class))).thenThrow(failure);

		assertThatThrownBy(() -> store.confirm(MEMBER_ID, request(), response())).isSameAs(failure);
	}

	private WonbankMemberLinkRequest request() {
		return new WonbankMemberLinkRequest("123", "테스트 회원", NationalityType.DOMESTIC, "01000000000", "0000000000000");
	}

	private WonbankMemberLinkResponse response() {
		return new WonbankMemberLinkResponse(REMOTE_LINK_ID, CUSTOMER_REF, "INSURANCE", "123");
	}
}