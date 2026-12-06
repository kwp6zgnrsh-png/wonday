package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.job.dto.MyJobPostingsResponse;
import com.wonday.farm.job.dto.WorkerJobPostingResponse;
import com.wonday.farm.job.dto.WorkerJobPostingsResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

// 응답 변환만 검증한다. 실제 HTTP·Security·DB 검증은 JobPostingHttpTests에 둔다.
class JobPostingReadContractAdviceTest {
	private final JobPostingReadContractAdvice advice = new JobPostingReadContractAdvice();
	private final JsonMapper json = JsonMapper.builder().build();

	@Test
	void legacyEmployerListAcceptsNewAndOldPostingsWithoutChangingStoredDto() {
		var original = new MyJobPostingsResponse(List.of(employer(1, null), employer(2, "TEST-WORK")));
		String body = json.writeValueAsString(respond(original, null));
		assertLegacyList(body);
		assertThat(original.jobPostings().getFirst().workTypeCode()).isNull();
		assertThat(original.jobPostings().get(1).workTypeCode()).isEqualTo("TEST-WORK");
	}

	@Test
	void legacyWorkerListAcceptsNewAndOldPostings() {
		var original = new WorkerJobPostingsResponse(List.of(worker(1, null), worker(2, "TEST-WORK")), 0, 20, false);
		assertLegacyList(json.writeValueAsString(respond(original, null)));
		assertThat(original.jobPostings().getFirst().workTypeCode()).isNull();
	}

	@Test
	void legacyDetailUsesAnEmptyCodeWithoutInventingAWorkType() {
		var original = detail(null);
		var result = (WorkerJobPostingResponse) respond(original, null);
		assertThat(result.workTypeCode()).isEmpty();
		assertThat(result.workTypeName()).isEqualTo("작업형태 미지정");
		assertThat(result.workGroupId()).isEqualTo(original.workGroupId());
		assertThat(original.workTypeCode()).isNull();
		assertThat(((WorkerJobPostingResponse) respond(detail("TEST-WORK"), null)).workTypeCode()).isEqualTo("TEST-WORK");
	}

	@Test
	void explicitVersionTwoPreservesRealNullsForEveryQueryResponse() {
		for (Object original : List.of(new MyJobPostingsResponse(List.of(employer(1, null))),
				new WorkerJobPostingsResponse(List.of(worker(1, null)), 0, 20, false), detail(null))) {
			assertThat(respond(original, "2")).isSameAs(original);
		}
	}

	@Test
	void unknownVersionKeepsLegacyContractAndErrorsAreNotChanged() {
		assertThat(((WorkerJobPostingResponse) respond(detail(null), "future")).workTypeCode()).isEmpty();
		Map<String, String> error = Map.of("code", "NOT_FOUND");
		assertThat(respond(error, null)).isSameAs(error);
	}

	private Object respond(Object body, String version) {
		var request = new MockHttpServletRequest();
		if (version != null) request.addHeader(JobPostingReadContractAdvice.HEADER, version);
		var response = new ServletServerHttpResponse(new MockHttpServletResponse());
		Object result = advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON, null,
			new ServletServerHttpRequest(request), response);
		assertThat(response.getHeaders().getVary()).contains(JobPostingReadContractAdvice.HEADER);
		assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
		assertThat(response.getHeaders().getFirst(JobPostingReadContractAdvice.HEADER)).isEqualTo("2".equals(version) ? "2" : "1");
		return result;
	}

	private static void assertLegacyList(String body) {
		List<Map<String, Object>> items = JsonPath.read(body, "$.jobPostings");
		assertThat(items).hasSize(2).allSatisfy(p -> assertThat(p.get("workTypeCode")).isInstanceOf(String.class));
		assertThat(items.getFirst()).containsEntry("workTypeCode", "").containsEntry("workTypeName", "작업형태 미지정")
			.containsEntry("workGroupId", "OPEN_FIELD_HARVEST");
		assertThat(items.get(1)).containsEntry("workTypeCode", "TEST-WORK").containsEntry("workTypeName", "기존 작업");
	}

	private static MyJobPostingsResponse.Posting employer(long id, String code) {
		return new MyJobPostingsResponse.Posting(id, "공고", "설명", "C", code, "주소", "GMT+9", 2, 120000,
			List.of(), null, null, "OPEN_FIELD_HARVEST", "작물", code == null ? null : "기존 작업", 0, 0, false, null, null);
	}
	private static WorkerJobPostingsResponse.Posting worker(long id, String code) {
		return new WorkerJobPostingsResponse.Posting(id, "공고", "주소", "C", "작물", code, code == null ? null : "기존 작업",
			2, 120000, List.of(), List.of(), null, null, "OPEN_FIELD_HARVEST");
	}
	private static WorkerJobPostingResponse detail(String code) {
		return new WorkerJobPostingResponse(1, "공고", "설명", "주소", "C", "작물", code, code == null ? null : "기존 작업",
			"GMT+9", 2, 120000, List.of(), null, null, "OPEN_FIELD_HARVEST");
	}
}
