package com.wonday.insurance.contract;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.member.MemberAccessService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
class AdminContractQueryService {
	private final MemberAccessService access;
	private final AdminContractRepository contracts;
	private final Clock clock;

	AdminContractView.Page<AdminContractView.Summary> list(long adminId, String name, Long memberId, Long contractId, String status, Long beforeId, int limit) {
		access.requireAdmin(adminId);
		String search=name==null?null:name.strip();
		if ((search!=null && (search.length()>100 || search.codePoints().anyMatch(Character::isISOControl)))
			|| (memberId!=null && memberId<=0) || (contractId!=null && contractId<=0) || (beforeId!=null && beforeId<=0)
			|| limit<1 || limit>100 || (status!=null && !status.matches("[A-Z][A-Z0-9_]{0,31}"))) throw AdminContractQueryException.invalidQuery();
		if(search!=null && search.isEmpty()) search=null;
		var rows=contracts.list(search,memberId,contractId,status,beforeId,now(),PageRequest.of(0,limit+1));
		boolean more=rows.size()>limit; var visible=rows.subList(0,Math.min(rows.size(),limit));
		return new AdminContractView.Page<>(visible.stream().map(this::summary).toList(),more,more?visible.getLast().getId():null);
	}
	AdminContractView.Detail detail(long adminId, String rawId) {
		access.requireAdmin(adminId);
		var row=contracts.detail(id(rawId),now()).orElseThrow(AdminContractQueryException::notFound);
		return new AdminContractView.Detail(summary(row),row.getTermsText());
	}
	private AdminContractView.Summary summary(AdminContractRepository.SummaryRow row) {
		return new AdminContractView.Summary(row.getId(),row.getMemberId(),row.getMemberName(),row.getProductVersionId(),row.getProductCode(),row.getProductName(),row.getProductVersionNo(),row.getStatus(),
			ApiTime.fromUtc(row.getAcceptedAt()),ApiTime.fromUtc(row.getCoverageFrom()),ApiTime.fromUtc(row.getCoverageTo()));
	}
	private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC); }
	private static long id(String raw) {
		try { if(raw!=null && raw.matches("[1-9][0-9]*")) return Long.parseLong(raw); } catch(NumberFormatException ignored) {}
		throw new AdminContractQueryException(HttpStatus.BAD_REQUEST,"INVALID_CONTRACT_ID","Invalid contract ID");
	}
}
