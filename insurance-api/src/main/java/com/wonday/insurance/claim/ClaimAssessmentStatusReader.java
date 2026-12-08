package com.wonday.insurance.claim;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.assessment.AssessmentRequestIds;

/* kwp6zgnrsh */
@Component
class ClaimAssessmentStatusReader {

	private final JdbcTemplate jdbc;
	private final boolean enabled;

	ClaimAssessmentStatusReader(JdbcTemplate jdbc, @Value("${insurance.assessment.enabled:false}") boolean enabled) {
		this.jdbc = jdbc;
		this.enabled = enabled;
	}

	/** 접수 번호로 최근 계산 요청을 찾는다. 요청 ID를 몰라도 새로고침·다른 관리자 화면에서 진행 상태를 이어서 볼 수 있다. */
	ClaimAssessmentView read(long claimCaseId, String claimStatus) {
		List<ClaimAssessmentView.Latest> rows = jdbc.query("""
			select j.request_id, j.status, j.target_index, j.assessment_id, j.error_code, j.requested_at, j.completed_at,
				case when j.status = 'CALCULATED'
					and json_type(json_extract(r.index_results_json, '$.score')) in ('INTEGER', 'DOUBLE', 'DECIMAL')
					then cast(json_extract(r.index_results_json, '$.score') as decimal(9, 4)) end as score
			from ai_analysis_job j
			left join risk_assessment r on r.id = j.assessment_id and r.claim_case_id = j.claim_case_id
			where j.claim_case_id = ? and j.request_id is not null
			order by j.id desc
			limit 1
			""", (row, index) -> {
			String requestId = row.getString(1);
			long assessmentId = row.getLong(4);
			Long nullableAssessmentId = row.wasNull() ? null : assessmentId;

			return new ClaimAssessmentView.Latest(requestId, row.getString(2), row.getString(3), nullableAssessmentId,
				row.getString(5), ApiTime.fromUtc(row.getObject(6, LocalDateTime.class)),
				ApiTime.fromUtc(row.getObject(7, LocalDateTime.class)),
				requestId.equals(AssessmentRequestIds.automatic(claimCaseId)), score(row.getBigDecimal(8)));
		}, claimCaseId);

		ClaimAssessmentView.Latest latest = rows.isEmpty() ? null : rows.getFirst();
		boolean waiting = latest != null && "REQUESTED".equals(latest.status());

		// 계산 요청은 심사 대기 접수만 받는다(WeatherAssessmentClaimReader). 결과 대기 중인 요청이 있으면 서버가 409로 거절한다.
		return new ClaimAssessmentView(enabled, enabled && "REVIEWING".equals(claimStatus) && !waiting, latest);
	}

	/** 0~100 범위의 저장된 워커 점수만 내보낸다. 범위 밖 값은 승인 정책과 같이 확인 필요로 본다. */
	private static @Nullable BigDecimal score(@Nullable BigDecimal value) {
		if (value == null || value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0) {
			return null;
		}
		return value.stripTrailingZeros().scale() < 0 ? value.setScale(0) : value.stripTrailingZeros();
	}
}
