package com.wonday.farm.work.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.service.RecruitmentCloseCodec;
import com.wonday.farm.work.validation.RecruitmentCloseInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// 기본 JsonMapper(standalone MockMvc 기본 변환기와 같은 계열)와 실제 Codec만 사용한다. Boot JsonMapper 구성은 미검증.
@DisplayName("WORK-05 요청 역직렬화 · 성공 응답 Codec")
class RecruitmentCloseJsonTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String HEX = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
	private final RecruitmentCloseCodec codec = new RecruitmentCloseCodec();

	@Test
	@DisplayName("문자열 확인값은 그대로 읽고, 대문자는 입력 검증에서 소문자로 정규화")
	void stringValue() {
		var request = JSON.readValue("{\"expectedTargetsVersion\":\"" + HEX.toUpperCase() + "\"}", RecruitmentCloseRequest.class);
		assertThat(request.expectedTargetsVersion()).isEqualTo(HEX.toUpperCase());
		assertThat(RecruitmentCloseInput.version(request)).isEqualTo(HEX);
	}

	@ParameterizedTest
	@ValueSource(strings = {"1234", "1.5", "true", "false", "[\"" + HEX + "\"]", "{\"value\":\"" + HEX + "\"}", "[]", "{}",
		"12345678901234567890123456789012345678901234567890123456789012345"})
	@DisplayName("비문자열 확인값(숫자·불리언·배열·객체)은 문자열로 자동 변환하지 않고 역직렬화 실패")
	void nonString(String raw) {
		assertThatThrownBy(() -> JSON.readValue("{\"expectedTargetsVersion\":" + raw + "}", RecruitmentCloseRequest.class))
			.isInstanceOf(JacksonException.class);
	}

	@Test
	@DisplayName("null·필드 누락은 null 값으로 읽히고 입력 검증에서 400")
	void nullOrMissing() {
		for (String json : new String[] {"{\"expectedTargetsVersion\":null}", "{}"}) {
			var request = JSON.readValue(json, RecruitmentCloseRequest.class);
			assertThat(request.expectedTargetsVersion()).as(json).isNull();
			assertThatThrownBy(() -> RecruitmentCloseInput.version(request)).isInstanceOf(RecruitmentCloseException.class);
		}
	}

	@Test
	@DisplayName("Codec: +09:00 오프셋·마이크로초·ID·집계를 그대로 보관·복원")
	void codecRoundTrip() {
		var closedAt = OffsetDateTime.parse("2026-11-30T10:00:00.123456+09:00");
		var response = new RecruitmentCloseResponse(10, 201, WorkSchedule.Status.CLOSED, 901L, closedAt, 2, 1);
		String payload = codec.encode(response);
		assertThat(payload).contains("\"closedAt\":\"2026-11-30T10:00:00.123456+09:00\"", "\"closureId\":901",
			"\"recruitmentStatus\":\"CLOSED\"", "\"confirmedCount\":2", "\"notSelectedCount\":1");
		var decoded = codec.decode(payload);
		assertThat(decoded).isEqualTo(response);
		assertThat(decoded.closedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(decoded.closedAt().getNano()).isEqualTo(123_456_000);
	}

	@Test
	@DisplayName("Codec: 마감 연결 없는 기존 CLOSED 응답의 closureId·closedAt null 유지")
	void codecNulls() {
		var response = new RecruitmentCloseResponse(10, 201, WorkSchedule.Status.CLOSED, null, null, 0, 0);
		String payload = codec.encode(response);
		assertThat(payload).contains("\"closureId\":null", "\"closedAt\":null");
		assertThat(codec.decode(payload)).isEqualTo(response);
	}

	@Test
	@DisplayName("Codec: 큰 ID(Long 캐시 범위 밖)도 같은 값으로 복원")
	void codecLargeIds() {
		var response = new RecruitmentCloseResponse(9_000_000_001L, 9_000_000_002L, WorkSchedule.Status.CLOSED, 9_000_000_003L,
			OffsetDateTime.parse("2026-11-30T00:00:00.000001+09:00"), 7, 3);
		var decoded = codec.decode(codec.encode(response));
		assertThat(decoded.closureId()).isEqualTo(9_000_000_003L);
		assertThat(decoded).isEqualTo(response);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "not json", "{\"jobPostingId\":", "[1,2]", "{\"recruitmentStatus\":\"UNKNOWN\"}",
		"{\"closedAt\":\"not-a-time\"}"})
	@DisplayName("Codec: 손상된 성공 기록은 예외(정상 응답으로 복원하지 않음)")
	void codecCorrupt(String payload) {
		assertThatThrownBy(() -> codec.decode(payload)).isInstanceOf(RuntimeException.class);
	}

	@Test
	@DisplayName("미리보기 응답 레코드: 이름·전화번호 필드가 없음")
	void previewFields() {
		assertThat(java.util.Arrays.stream(RecruitmentClosePreviewResponse.class.getRecordComponents()).map(c -> c.getName()))
			.containsExactly("jobPostingId", "workScheduleId", "workDate", "recruitmentStatus", "targetsVersion", "confirmedCount",
				"pendingCount", "items");
		assertThat(java.util.Arrays.stream(RecruitmentClosePreviewResponse.Target.class.getRecordComponents()).map(c -> c.getName()))
			.containsExactly("applicationId", "workerId", "applicationRound", "applicationStatus", "assignmentId", "workStatus");
	}
}
