package com.wonday.farm.change.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.LongStream;

import com.wonday.farm.change.dto.WorkCancellationAllRequest;
import com.wonday.farm.change.dto.WorkCancellationAllResponse;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// 성공 응답 보관 코덱 + 요청 DTO 역직렬화. 기본 JsonMapper이며 Boot 구성과 같다고 증명하지 않는다.
@DisplayName("CHANGE-05 성공 응답 보관·복원과 요청 JSON")
class WorkCancellationAllCodecTest {
	private final WorkCancellationAllCodec codec = new WorkCancellationAllCodec();
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static WorkCancellationAllResponse.Item item(long id, String at) {
		var time = OffsetDateTime.parse(at);
		return new WorkCancellationAllResponse.Item(id, id + 2000, WorkChange.Type.CANCELLED, "1", time, time, time);
	}

	@Test
	@DisplayName("보관·복원: ID·집계·상태·오프셋(+09:00·+05:30·Z)·마이크로초 그대로")
	void roundTrip() {
		var original = new WorkCancellationAllResponse(101, 201, WorkSchedule.Status.CLOSED, 3, 1, 2, List.of(
			item(7001, "2026-12-05T12:04:05.123456+09:00"), item(7002, "2026-12-05T08:34:05.000001+05:30"),
			item(7003, "2026-12-05T03:04:05Z")));
		var payload = codec.encode(original);
		var restored = codec.decode(payload);
		assertThat(restored).isEqualTo(original);
		assertThat(restored.items().get(0).effectiveAt().getOffset().getTotalSeconds()).isEqualTo(9 * 3600);
		assertThat(restored.items().get(1).effectiveAt().getOffset().getTotalSeconds()).isEqualTo(5 * 3600 + 1800);
		assertThat(restored.items().get(1).updatedAt().getNano()).isEqualTo(1000);
		assertThat(payload).contains("\"2026-12-05T12:04:05.123456+09:00\"", "\"2026-12-05T08:34:05.000001+05:30\"", "\"sourceVersion\":\"1\"");
	}

	@Test
	@DisplayName("빈 items·많은 items(2,000건)도 손실 없이 복원")
	void emptyAndLarge() {
		var empty = new WorkCancellationAllResponse(101, 201, WorkSchedule.Status.CLOSED, 0, 2, 0, List.of());
		assertThat(codec.decode(codec.encode(empty))).isEqualTo(empty);
		var many = LongStream.rangeClosed(1, 2000).mapToObj(id -> item(id, "2026-12-05T12:04:05.123456+09:00")).toList();
		var large = new WorkCancellationAllResponse(101, 201, WorkSchedule.Status.CLOSED, 2000, 0, 0, many);
		assertThat(codec.decode(codec.encode(large))).isEqualTo(large);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "not json", "[]", "{\"jobPostingId\":\"x\"}", "{\"items\":[{\"effectiveAt\":\"bad\"}]}",
		"{\"recruitmentStatus\":\"UNKNOWN\"}"})
	@DisplayName("손상된 보관 본문은 예외 (정상 응답으로 복원하지 않음)")
	void corrupted(String payload) {
		assertThatThrownBy(() -> codec.decode(payload)).isInstanceOf(JacksonException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"1", "true", "[\"a\"]", "{}", "1.5"})
	@DisplayName("요청 DTO: 네 필드 모두 숫자·불리언·배열·객체를 문자열로 바꾸지 않음")
	void requestStringsOnly(String raw) {
		for (var field : List.of("expectedTargetsVersion", "reasonCode", "weatherReasonCode", "reasonDetail")) {
			assertThatThrownBy(() -> JSON.readValue("{\"" + field + "\":" + raw + "}", WorkCancellationAllRequest.class))
				.as(field + "=" + raw).isInstanceOf(JacksonException.class);
		}
	}

	@Test
	@DisplayName("요청 DTO: null·생략은 null, 문자열은 원문 그대로")
	void requestNulls() {
		assertThat(JSON.readValue("{\"expectedTargetsVersion\":null,\"reasonCode\":\"OTHER\"}", WorkCancellationAllRequest.class))
			.isEqualTo(new WorkCancellationAllRequest(null, "OTHER", null, null));
		assertThat(JSON.readValue("{\"reasonDetail\":\"  a  \"}", WorkCancellationAllRequest.class).reasonDetail()).isEqualTo("  a  ");
	}
}
