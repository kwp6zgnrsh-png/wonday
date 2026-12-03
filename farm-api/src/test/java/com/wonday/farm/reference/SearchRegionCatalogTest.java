package com.wonday.farm.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.exception.JobPostingException;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.job.service.JobPostingService;
import com.wonday.farm.job.testsupport.JobPostingFixtures;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import jakarta.validation.Validation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

// 지역 목록과 신규 등록의 지역 필수 검사 단위 테스트(검증자 작성, 2026-12-03). 저장소는 mock이다.
// 공식 원본과의 대조(외부 조회)는 하지 않는다. 목록 파일의 내부 일관성만 본다.
@DisplayName("검색 지역 목록과 신규 등록")
class SearchRegionCatalogTest {
	private final MemberRepository members = mock(MemberRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);

	@Test
	@DisplayName("코드는 중복 없이 5자리이고 앞 두 자리가 시도 코드이며 시도 이름이 하나로 정해진다")
	void consistent() {
		var codes = new HashSet<String>();
		var names = new HashMap<String, String>();
		for (var d : SearchRegionCatalog.districts()) {
			assertThat(codes.add(d.code())).as(d.code()).isTrue();
			assertThat(d.code()).matches("\\d{5}").startsWith(d.provinceCode());
			assertThat(names.computeIfAbsent(d.provinceCode(), x -> d.provinceName())).isEqualTo(d.provinceName());
		}
		assertThat(names.keySet()).contains("11", "41", "43");
	}

	@Test
	@DisplayName("일반시 전체는 일반구를 포함하고, 일반구·다른 시는 자기만 포함하며 시도를 넘지 않는다")
	void cityCoversWards() {
		assertThat(SearchRegionCatalog.coveredDistricts("41110")).contains("41110", "41111", "41113", "41115", "41117").doesNotContain("41130", "41500");
		assertThat(SearchRegionCatalog.coveredDistricts("41111")).containsExactly("41111");
		assertThat(SearchRegionCatalog.coveredDistricts("41500")).containsExactly("41500");
		for (var d : SearchRegionCatalog.districts()) {
			var covered = SearchRegionCatalog.coveredDistricts(d.code());
			assertThat(covered).contains(d.code()).allMatch(code -> code.startsWith(d.provinceCode()));
		}
	}

	@Test
	@DisplayName("시도·시군구만 알려진 코드로 본다")
	void known() {
		assertThat(SearchRegionCatalog.known("41")).isTrue();
		assertThat(SearchRegionCatalog.known("41500")).isTrue();
		for (String bad : new String[] {null, "", "4", "00", "99999", "415", "4150010100"}) assertThat(SearchRegionCatalog.known(bad)).as(bad).isFalse();
	}

	private static CreateJobPostingRequest request(String province, String district) {
		var r = JobPostingFixtures.request("GMT+9", JobPostingFixtures.defaultSchedule());
		return new CreateJobPostingRequest(r.title(), r.description(), r.cropCode(), r.workTypeCode(), r.workLocation(), r.latitude(), r.longitude(),
			r.timeZone(), r.headcount(), r.dailyWage(), r.schedules(), r.workGroupId(), province, district);
	}

	private JobPostingService service() {
		var employer = new Member("e", "h", "n", MemberRole.EMPLOYER);
		ReflectionTestUtils.setField(employer, "id", 1L);
		given(members.findById(1L)).willReturn(Optional.of(employer));
		return new JobPostingService(members, postings, schedules);
	}

	@ParameterizedTest
	@CsvSource(value = {"NULL,NULL", "41,NULL", "NULL,41500", "11,41500", "41,99999", "41,41"}, nullValues = "NULL")
	@DisplayName("신규 등록은 지역이 없거나 짝이 틀리면 저장하지 않는다")
	void createRequiresRegion(String province, String district) {
		assertThatThrownBy(() -> service().create(1L, request(province, district)))
			.isInstanceOfSatisfying(JobPostingException.class, e -> assertThat(e.code()).isEqualTo("INVALID_SEARCH_REGION"));
		verifyNoInteractions(postings, schedules);
	}

	@Test
	@DisplayName("요청 검사도 두 지역 코드를 모두 요구한다")
	void requestValidation() {
		try (var factory = Validation.buildDefaultValidatorFactory()) {
			var v = factory.getValidator();
			assertThat(v.validate(request("41", "41500"))).isEmpty();
			assertThat(v.validate(request(null, null))).extracting(x -> x.getPropertyPath().toString()).contains("provinceCode", "districtCode");
			assertThat(v.validate(request(" ", "415000"))).extracting(x -> x.getPropertyPath().toString()).contains("provinceCode", "districtCode");
		}
	}

	@Test
	@DisplayName("신규 등록은 고른 지역을 버전 1·고용주 확인으로 저장한다")
	void createStoresRegion() {
		given(postings.save(any(JobPosting.class))).willAnswer(call -> {
			JobPosting posting = call.getArgument(0);
			ReflectionTestUtils.setField(posting, "id", 9L);
			return posting;
		});
		given(schedules.saveAll(any())).willReturn(List.of());

		service().create(1L, request("41", "41500"));

		var saved = ArgumentCaptor.forClass(JobPosting.class);
		verify(postings).save(saved.capture());
		assertThat(saved.getValue().getProvinceCode()).isEqualTo("41");
		assertThat(saved.getValue().getDistrictCode()).isEqualTo("41500");
		assertThat(saved.getValue().getSearchRegionVersion()).isEqualTo(1);
		assertThat(saved.getValue().getSearchRegionSource()).isEqualTo("EMPLOYER");
		assertThat(saved.getValue().getSearchRegionConfirmedAt()).isNotNull();
	}

	@Test
	@DisplayName("지역이 없는 기존 자료는 비어 있는 상태로 남고 잘못된 확인은 값을 바꾸지 않는다")
	void legacyStaysNull() {
		var legacy = new JobPosting(new Member("e", "h", "n", MemberRole.EMPLOYER), request(null, null));
		assertThat(legacy.getProvinceCode()).isNull();
		assertThat(legacy.getSearchRegionVersion()).isZero();
		assertThatThrownBy(() -> legacy.confirmSearchRegion("11", "41500", LocalDateTime.now())).isInstanceOf(JobPostingException.class);
		assertThat(legacy.getDistrictCode()).isNull();
		assertThat(legacy.getSearchRegionVersion()).isZero();
	}
}
