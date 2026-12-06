package com.wonday.farm.job.api;

import com.wonday.farm.job.dto.MyJobPostingsResponse;
import com.wonday.farm.job.dto.WorkerJobPostingResponse;
import com.wonday.farm.job.dto.WorkerJobPostingsResponse;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

// 이미 열린 이전 웹은 문자열을 요구한다. 조회 표현만 호환하며 저장·이력·약정은 바꾸지 않는다.
@RestControllerAdvice(assignableTypes = {WorkerJobPostingApi.class, MyJobPostingApi.class})
public class JobPostingReadContractAdvice implements ResponseBodyAdvice<Object> {

	public static final String HEADER = "X-Farm-Posting-Contract";

	@Override
	public boolean supports(MethodParameter parameter, Class<? extends HttpMessageConverter<?>> converter) {
		Class<?> type = parameter.getContainingClass();
		return type == WorkerJobPostingApi.class || type == MyJobPostingApi.class;
	}

	@Override
	public Object beforeBodyWrite(Object body, MethodParameter parameter, MediaType mediaType,
			Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
		boolean modern = "2".equals(request.getHeaders().getFirst(HEADER));
		response.getHeaders().add(HttpHeaders.VARY, HEADER);
		response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-store");
		response.getHeaders().set(HEADER, modern ? "2" : "1");
		return modern ? body : legacy(body);
	}

	static Object legacy(Object body) {
		if (body instanceof MyJobPostingsResponse page) {
			return new MyJobPostingsResponse(page.jobPostings().stream().map(p ->
				new MyJobPostingsResponse.Posting(p.jobPostingId(), p.title(), p.description(), p.cropCode(), code(p.workTypeCode()),
					p.workLocation(), p.timeZone(), p.headcount(), p.dailyWage(), p.schedules(), p.latitude(), p.longitude(),
					p.workGroupId(), p.cropName(), name(p.workTypeCode(), p.workTypeName()), p.applicantCount(), p.pendingCount(), p.recruiting(), p.provinceCode(), p.districtCode()))
				.toList(), page.summary(), page.asOf());
		}
		if (body instanceof WorkerJobPostingsResponse page) {
			return new WorkerJobPostingsResponse(page.jobPostings().stream().map(p ->
				new WorkerJobPostingsResponse.Posting(p.jobPostingId(), p.title(), p.workLocation(), p.cropCode(), p.cropName(),
					code(p.workTypeCode()), name(p.workTypeCode(), p.workTypeName()), p.headcount(), p.dailyWage(), p.recruitingWorkDates(),
					p.recruitingSchedules(), p.latitude(), p.longitude(), p.workGroupId())).toList(), page.page(), page.size(), page.hasNext());
		}
		if (body instanceof WorkerJobPostingResponse p) {
			return new WorkerJobPostingResponse(p.jobPostingId(), p.title(), p.description(), p.workLocation(), p.cropCode(), p.cropName(),
				code(p.workTypeCode()), name(p.workTypeCode(), p.workTypeName()), p.timeZone(), p.headcount(), p.dailyWage(), p.schedules(),
				p.latitude(), p.longitude(), p.workGroupId());
		}
		return body;
	}

	private static String code(String value) { return value == null ? "" : value; }
	private static String name(String code, String value) { return code == null ? "작업형태 미지정" : value; }
}
