package com.wonday.farm.job.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import com.wonday.farm.job.serialization.StrictCoordinateDeserializer;
import com.wonday.farm.job.serialization.StrictIntegerDeserializer;
import com.wonday.farm.job.serialization.StrictLocalDateDeserializer;
import com.wonday.farm.job.serialization.StrictLocalDateTimeDeserializer;
import com.wonday.farm.job.serialization.StrictLongDeserializer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

// 소유자 ID와 모집 상태는 서버에서 지정한다. 시간은 timeZone 기준의 현지 일시다.
public record CreateJobPostingRequest(
	@NotBlank @Size(max = 200) String title,
	@NotBlank String description,
	@NotBlank @Size(max = 40) String cropCode,
	// 이전 클라이언트 호환용 선택 필드. 신규 등록 화면은 작업군만 전송한다.
	@Size(max = 40) String workTypeCode,
	@NotBlank @Size(max = 500) String workLocation,
	// 반올림 전 원본 값의 범위를 검사한다. 숫자 문자열의 자동 변환도 허용하지 않는다.
	@NotNull @DecimalMin("-90") @DecimalMax("90")
	@JsonDeserialize(using = StrictCoordinateDeserializer.class) BigDecimal latitude,
	@NotNull @DecimalMin("-180") @DecimalMax("180")
	@JsonDeserialize(using = StrictCoordinateDeserializer.class) BigDecimal longitude,
	@NotBlank @Size(max = 64) String timeZone,
	@NotNull @Positive @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer headcount,
	@NotNull @Positive @JsonDeserialize(using = StrictLongDeserializer.class) Long dailyWage,
	@NotEmpty List<@NotNull @Valid Schedule> schedules,
	@NotBlank @jakarta.validation.constraints.Pattern(regexp = com.wonday.farm.job.validation.WorkGroupValidator.PATTERN)
	@JsonDeserialize(using = com.wonday.farm.job.serialization.StrictWorkGroupDeserializer.class) String workGroupId,
	@NotBlank @Size(max = 2) String provinceCode,
	@NotBlank @Size(max = 5) String districtCode
) {
	// 기존 이력·Java 호출 호환용이다. 신규 등록 서비스·HTTP는 지역 필수를 검사한다.
	public CreateJobPostingRequest(String title, String description, String cropCode, String workTypeCode,
		String workLocation, BigDecimal latitude, BigDecimal longitude, String timeZone, Integer headcount,
		Long dailyWage, List<Schedule> schedules, String workGroupId) {
		this(title, description, cropCode, workTypeCode, workLocation, latitude, longitude, timeZone,
			headcount, dailyWage, schedules, workGroupId, null, null);
	}
	public record Schedule(
		@NotNull @JsonDeserialize(using = StrictLocalDateDeserializer.class) LocalDate workDate,
		@NotNull @JsonDeserialize(using = StrictLocalDateTimeDeserializer.class) LocalDateTime plannedStartAt,
		@NotNull @JsonDeserialize(using = StrictLocalDateTimeDeserializer.class) LocalDateTime plannedEndAt,
		@JsonDeserialize(using = StrictLocalDateTimeDeserializer.class) LocalDateTime breakStartAt,
		@JsonDeserialize(using = StrictLocalDateTimeDeserializer.class) LocalDateTime breakEndAt
	) {}
}
