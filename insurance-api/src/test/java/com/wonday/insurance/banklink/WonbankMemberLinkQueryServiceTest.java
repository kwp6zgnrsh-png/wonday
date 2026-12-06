package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.member.MemberAccessService;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 회원 연결 조회 서비스 단위 테스트")
class WonbankMemberLinkQueryServiceTest {

	private static final long MEMBER_ID = 123L;

	private static final String CUSTOMER_REF = "11111111-2222-4333-8444-555555555555";

	@Mock
	private MemberAccessService members;

	@Mock
	private WonbankMemberLinkRepository links;

	private WonbankMemberLinkQueryService service;

	@BeforeEach
	void setUp() {
		service = new WonbankMemberLinkQueryService(members, links);
	}

	@Test
	@DisplayName("연결이 없으면 본인의 미연결 상태를 반환한다")
	void returnsUnlinkedState() {
		when(links.findByMemberId(MEMBER_ID)).thenReturn(Optional.empty());

		WonbankMemberLinkView result = service.find(MEMBER_ID);

		assertThat(result.memberId()).isEqualTo(MEMBER_ID);
		assertThat(result.linked()).isFalse();
		assertThat(result.linkId()).isNull();
		assertThat(result.customerRef()).isNull();
		assertThat(result.linkedAt()).isNull();
		assertThat(result.lastVerifiedAt()).isNull();

		InOrder order = inOrder(members, links);

		order.verify(members).requireWorker(MEMBER_ID);
		order.verify(links).findByMemberId(MEMBER_ID);

		verifyNoMoreInteractions(members, links);
	}

	@Test
	@DisplayName("본인 연결과 최초 및 마지막 확인 시각을 GMT+9로 반환한다")
	void returnsSavedConnection() {
		WonbankMemberLinkResponse response = new WonbankMemberLinkResponse(7L, CUSTOMER_REF, "INSURANCE", "123");

		WonbankMemberLink saved = WonbankMemberLink.confirmed(MEMBER_ID, response, LocalDateTime.of(2026, 12, 5, 0, 0));

		saved.confirmAgain(response, LocalDateTime.of(2026, 12, 5, 1, 0));

		when(links.findByMemberId(MEMBER_ID)).thenReturn(Optional.of(saved));

		WonbankMemberLinkView result = service.find(MEMBER_ID);

		assertThat(result.memberId()).isEqualTo(MEMBER_ID);
		assertThat(result.linked()).isTrue();
		assertThat(result.linkId()).isEqualTo(7L);
		assertThat(result.customerRef()).isEqualTo(CUSTOMER_REF);

		assertThat(result.linkedAt()).isEqualTo(OffsetDateTime.parse("2026-12-05T09:00:00+09:00"));
		assertThat(result.lastVerifiedAt()).isEqualTo(OffsetDateTime.parse("2026-12-05T10:00:00+09:00"));

		InOrder order = inOrder(members, links);

		order.verify(members).requireWorker(MEMBER_ID);
		order.verify(links).findByMemberId(MEMBER_ID);

		verifyNoMoreInteractions(members, links);
	}

	@Test
	@DisplayName("근로자 권한이 없으면 연결 정보를 조회하지 않는다")
	void rejectsUnauthorizedRoleBeforeQuery() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.FORBIDDEN, "Worker account required");

		doThrow(failure).when(members).requireWorker(MEMBER_ID);

		assertThatThrownBy(() -> service.find(MEMBER_ID)).isSameAs(failure);

		verifyNoInteractions(links);
	}
}