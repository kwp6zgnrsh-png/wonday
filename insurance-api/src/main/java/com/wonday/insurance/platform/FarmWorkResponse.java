package com.wonday.insurance.platform;

import com.wonday.insurance.work.WorkGroupId;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

final class FarmWorkResponse {

	private FarmWorkResponse() {}

	enum ChangeType { CANCELLED, EARLY_ENDED }
	enum ReasonCode { WEATHER, FARM_CIRCUMSTANCES, OTHER }
	enum WeatherReasonCode { RAIN, WIND, HEAT, OTHER }

	record Page(
		@NotNull @Positive Long workerId,
		@NotNull @Size(max = 500) List<@NotNull @Valid Change> items,
		@NotBlank @Size(max = 4096) String nextCursor,
		@NotNull Boolean hasMore) {}

	record Change(
		@NotNull @Positive Long changeId,
		@NotBlank @Size(max = 100) String sourceVersion,
		@NotNull @Positive Long assignmentId,
		@NotNull ChangeType changeType,
		@NotNull ReasonCode reasonCode,
		WeatherReasonCode weatherReasonCode,
		String reasonDetail,
		@NotNull OffsetDateTime effectiveAt,
		@NotNull OffsetDateTime recordedAt,
		@NotNull OffsetDateTime updatedAt) {}

	// 이전 API의 좌표 없는 약정도 읽을 수 있도록 좌표에는 NotNull을 적용하지 않는다.
	record Assignment(
		@NotNull @Positive Long assignmentId,
		@NotNull @Positive Long workerId,
		@NotNull OffsetDateTime confirmedAt,
		@NotNull LocalDate agreedWorkDate,
		@NotBlank @Size(max = 64) String agreedTimeZone,
		@NotBlank @Size(max = 500) String agreedWorkLocation,
		@NotBlank @Size(max = 40) String agreedCropCode,
		@Size(max = 40) String agreedWorkTypeCode,
		@NotNull OffsetDateTime agreedStartAt,
		@NotNull OffsetDateTime agreedEndAt,
		OffsetDateTime agreedBreakStartAt,
		OffsetDateTime agreedBreakEndAt,
		@NotNull @Positive Long agreedDailyWage,
		@DecimalMin("-90") @DecimalMax("90")
		@JsonDeserialize(using = CoordinateDeserializer.class) BigDecimal agreedLatitude,
		@DecimalMin("-180") @DecimalMax("180")
		@JsonDeserialize(using = CoordinateDeserializer.class) BigDecimal agreedLongitude,
		// 기존 약정의 누락·null은 허용한다. 값이 있으면 합의한 6개 문자열만 역직렬화한다.
		WorkGroupId agreedWorkGroupId) {
		// 작업군만 사용하는 신규 약정은 코드가 null이다. 기존 코드가 있으면 원문을 보존한다.
		@jakarta.validation.constraints.AssertTrue
		@com.fasterxml.jackson.annotation.JsonIgnore
		public boolean isWorkTypeCompatible() {
			return agreedWorkTypeCode == null ? agreedWorkGroupId != null : !agreedWorkTypeCode.isBlank();
		}
	}
}
