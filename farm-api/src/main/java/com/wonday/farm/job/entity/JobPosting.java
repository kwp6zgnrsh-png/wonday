package com.wonday.farm.job.entity;

import java.math.BigDecimal;

import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.validation.WorkLocationValidator;
import com.wonday.farm.member.Member;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "job_posting")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobPosting {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "employer_id", nullable = false)
	private Member employer;

	@Column(nullable = false, length = 200)
	private String title;

	@Column(nullable = false, columnDefinition = "TEXT")
	private String description;

	@Column(name = "crop_code", nullable = false, length = 40)
	private String cropCode;

	// 기존 작업형태 값은 보존한다. 작업군만 사용하는 신규 공고·약정은 null이다.
	@Column(name = "work_type_code", length = 40)
	private String workTypeCode;

	@Column(name = "work_group_id", length = 40)
	private String workGroupId;

	@Column(name = "work_location", nullable = false, length = 500)
	private String workLocation;

	// 기존 공고에는 좌표가 없을 수 있다. 신규 등록은 요청 검증에서 양쪽 모두 필수다.
	@Column(precision = 9, scale = 6)
	private BigDecimal latitude;

	@Column(precision = 9, scale = 6)
	private BigDecimal longitude;

	@Column(name = "time_zone", length = 64)
	private String timeZone;

	// 기존 DB 컬럼명을 유지하며 API에서는 날짜마다 적용할 공통 정원·일급으로 제공한다.
	@Column(name = "default_headcount", nullable = false)
	private int headcount;

	@Column(name = "default_daily_wage", nullable = false)
	private long dailyWage;

	@Column(name = "province_code", length = 2) private String provinceCode;
	@Column(name = "district_code", length = 5) private String districtCode;
	@Column(name = "search_region_version", nullable = false) private int searchRegionVersion;
	@Column(name = "search_region_confirmed_at") private java.time.LocalDateTime searchRegionConfirmedAt;
	@Column(name = "search_region_source", length = 24) private String searchRegionSource;

	public void confirmSearchRegion(String province, String district, java.time.LocalDateTime now) {
		com.wonday.farm.reference.SearchRegionCatalog.require(province, district);
		provinceCode = province; districtCode = district;
		searchRegionVersion = Math.incrementExact(searchRegionVersion);
		searchRegionConfirmedAt = now; searchRegionSource = "EMPLOYER";
	}

	public void updateWorkGroup(String value) {
		com.wonday.farm.job.validation.WorkGroupValidator.require(value);
		workGroupId = value;
	}

	public JobPosting(Member employer, CreateJobPostingRequest request) {
		this.employer = employer;
		title = request.title();
		description = request.description();
		cropCode = request.cropCode();
		workTypeCode = request.workTypeCode() == null || request.workTypeCode().isBlank() ? null : request.workTypeCode();
		workGroupId = request.workGroupId();
		workLocation = request.workLocation();
		latitude = WorkLocationValidator.normalizeLatitude(request.latitude());
		longitude = WorkLocationValidator.normalizeLongitude(request.longitude());
		timeZone = request.timeZone();
		headcount = request.headcount();
		dailyWage = request.dailyWage();
		if (request.provinceCode() != null || request.districtCode() != null)
			confirmSearchRegion(request.provinceCode(), request.districtCode(), java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
	}
}
