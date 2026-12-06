package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankCommunicationException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banking.WonbankMemberLinkClient;
import com.wonday.insurance.banking.WonbankMemberLinkRequest;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.member.NationalityType;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 회원 연결 흐름 서비스 단위 테스트")
class WonbankMemberLinkServiceTest {

	private static final long MEMBER_ID = 123L;

	private static final String CUSTOMER_REF = "11111111-2222-4333-8444-555555555555";

	@Mock
	private WonbankMemberIdentityReader identityReader;

	@Mock
	private WonbankMemberLinkClient client;

	@Mock
	private WonbankMemberLinkStore store;

	private WonbankMemberLinkService service;

	@BeforeEach
	void setUp() {
		service = new WonbankMemberLinkService(identityReader, client, store);
	}

	@Test
	@DisplayName("회원 조회와 원뱅킹 호출 및 저장을 순서대로 실행하고 GMT+9 응답을 반환한다")
	void linksAndReturnsSavedConnection() {
		WonbankMemberLinkRequest request = request();
		WonbankMemberLinkResponse response = response();

		WonbankMemberLink saved = WonbankMemberLink.confirmed(MEMBER_ID, response, LocalDateTime.of(2026, 12, 5, 0, 0));

		when(identityReader.read(MEMBER_ID)).thenReturn(request);
		when(client.link(request)).thenReturn(response);
		when(store.confirm(MEMBER_ID, request, response)).thenReturn(saved);

		WonbankMemberLinkView result = service.link(MEMBER_ID);

		assertThat(result.memberId()).isEqualTo(MEMBER_ID);
		assertThat(result.linked()).isTrue();
		assertThat(result.linkId()).isEqualTo(7L);
		assertThat(result.customerRef()).isEqualTo(CUSTOMER_REF);

		assertThat(result.linkedAt()).isEqualTo(OffsetDateTime.parse("2026-12-05T09:00:00+09:00"));
		assertThat(result.lastVerifiedAt()).isEqualTo(OffsetDateTime.parse("2026-12-05T09:00:00+09:00"));

		InOrder order = inOrder(identityReader, client, store);

		order.verify(identityReader).read(MEMBER_ID);
		order.verify(client).link(request);
		order.verify(store).confirm(MEMBER_ID, request, response);

		verifyNoMoreInteractions(identityReader, client, store);
	}

	@Test
	@DisplayName("회원 정보를 준비하지 못하면 원뱅킹 호출과 저장을 실행하지 않는다")
	void stopsWhenIdentityPreparationFails() {
		WonbankMemberLinkException failure = new WonbankMemberLinkException(HttpStatus.CONFLICT,
			"MEMBER_IDENTITY_INCOMPLETE", "본인확인 정보를 보완해 주세요.");

		when(identityReader.read(MEMBER_ID)).thenThrow(failure);

		assertThatThrownBy(() -> service.link(MEMBER_ID)).isSameAs(failure);

		verifyNoInteractions(client, store);
	}

	@Test
	@DisplayName("원뱅킹이 연결을 거절하면 보험 DB에 저장하지 않는다")
	void stopsWhenWonbankRejectsConnection() {
		WonbankMemberLinkRequest request = request();

		WonbankMemberLinkException failure = new WonbankMemberLinkException(HttpStatus.NOT_FOUND,
			"WONBANK_CUSTOMER_NOT_MATCHED", "일치하는 원뱅킹 고객을 찾을 수 없습니다.");

		when(identityReader.read(MEMBER_ID)).thenReturn(request);
		when(client.link(request)).thenThrow(failure);

		assertThatThrownBy(() -> service.link(MEMBER_ID)).isSameAs(failure);

		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("원뱅킹 응답이 불명확하면 성공으로 저장하거나 자동 재호출하지 않는다")
	void propagatesTimeoutWithoutSavingOrRetrying() {
		WonbankMemberLinkRequest request = request();

		WonbankCommunicationException failure = new WonbankCommunicationException(Reason.TIMEOUT);

		when(identityReader.read(MEMBER_ID)).thenReturn(request);
		when(client.link(request)).thenThrow(failure);

		assertThatThrownBy(() -> service.link(MEMBER_ID)).isSameAs(failure);

		InOrder order = inOrder(identityReader, client);

		order.verify(identityReader).read(MEMBER_ID);
		order.verify(client).link(request);

		verifyNoMoreInteractions(identityReader, client);
		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("원뱅킹 성공 후 보험 DB 저장이 실패하면 성공 응답을 반환하지 않는다")
	void propagatesLocalStorageFailure() {
		WonbankMemberLinkRequest request = request();
		WonbankMemberLinkResponse response = response();

		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("테스트용 보험 DB 저장 실패");

		when(identityReader.read(MEMBER_ID)).thenReturn(request);
		when(client.link(request)).thenReturn(response);
		when(store.confirm(MEMBER_ID, request, response)).thenThrow(failure);

		assertThatThrownBy(() -> service.link(MEMBER_ID)).isSameAs(failure);

		InOrder order = inOrder(identityReader, client, store);

		order.verify(identityReader).read(MEMBER_ID);
		order.verify(client).link(request);
		order.verify(store).confirm(MEMBER_ID, request, response);

		verifyNoMoreInteractions(identityReader, client, store);
	}

	private WonbankMemberLinkRequest request() {
		return new WonbankMemberLinkRequest("123", "테스트 회원", NationalityType.DOMESTIC, "01000000000", "0000000000000");
	}

	private WonbankMemberLinkResponse response() {
		return new WonbankMemberLinkResponse(7L, CUSTOMER_REF, "INSURANCE", "123");
	}
}